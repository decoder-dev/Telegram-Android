/*
 * This is the source code of tgnet library v. 1.1
 * It is licensed under GNU GPL v. 2 or later.
 * You should have received a copy of the license in this archive (see LICENSE).
 */

#include <dlfcn.h>
#include <errno.h>
#include <ifaddrs.h>
#include <arpa/inet.h>
#include <cstring>
#include "EngineHost.h"
#include "ConnectionsManager.h"
#include "FileLog.h"

// The engine lists the device's interfaces (route hints, cellular detection) with getifaddrs, which bionic has from
// Android 7 (API 24) on; minSdk is 23. These look the functions up in libc at run time: on Android 6 the list is
// unavailable (ENOSYS) and the engine goes on without it.
extern "C" {
typedef int (*GetIfAddrsFunc)(struct ifaddrs **);
typedef void (*FreeIfAddrsFunc)(struct ifaddrs *);

static void *libcHandle() {
    static void *handle = dlopen("libc.so", RTLD_NOW | RTLD_NOLOAD);
    return handle;
}

int getifaddrs(struct ifaddrs **list) {
    static auto function = (GetIfAddrsFunc) (libcHandle() != nullptr ? dlsym(libcHandle(), "getifaddrs") : nullptr);
    if (function == nullptr) {
        errno = ENOSYS;
        return -1;
    }
    return function(list);
}

void freeifaddrs(struct ifaddrs *list) {
    static auto function = (FreeIfAddrsFunc) (libcHandle() != nullptr ? dlsym(libcHandle(), "freeifaddrs") : nullptr);
    if (function != nullptr && list != nullptr) {
        function(list);
    }
}
}

// The ABI the header in prebuild/include/mtproto_engine describes; an archive of another one is not used.
static const uint32_t ENGINE_ABI_VERSION = 6;

EngineEvent::~EngineEvent() {
    if (payload != nullptr) {
        mt_buffer_free(payload);
        payload = nullptr;
    }
}

const uint8_t *EngineEvent::payloadData() const {
    return payload != nullptr ? mt_buffer_data(payload) : nullptr;
}

size_t EngineEvent::payloadLength() const {
    return payload != nullptr ? mt_buffer_length(payload) : 0;
}

EngineHost *EngineHost::getInstance() {
    static EngineHost *instance = []() -> EngineHost * {
        if (mt_engine_abi_version() != ENGINE_ABI_VERSION) {
            if (LOGS_ENABLED) DEBUG_E("mtproto-engine: ABI %u, expected %u", mt_engine_abi_version(), ENGINE_ABI_VERSION);
            return nullptr;
        }
        auto host = new EngineHost();
        if (host->mtEngine == nullptr) {
            if (LOGS_ENABLED) DEBUG_E("mtproto-engine: engine did not start");
            delete host;
            return nullptr;
        }
        return host;
    }();
    return instance;
}

#ifdef ANDROID
// The app-owned JNI callback is held for process lifetime; resolver threads are created by Rust,
// not by Java. No JNI environment or local reference is used on another thread.
static JavaVM *proxyResolverVm = nullptr;
static jclass proxyResolverClass = nullptr;
static jmethodID proxyResolverMethod = nullptr;

bool EngineHost::initProxyResolver(JavaVM *vm, JNIEnv *env) {
    jclass local = env->FindClass("org/telegram/messenger/banana/ProxyDnsResolver");
    if (local == nullptr) return false;
    jclass global = (jclass) env->NewGlobalRef(local);
    env->DeleteLocalRef(local);
    if (global == nullptr) return false;
    jmethodID method = env->GetStaticMethodID(global, "resolve", "(Ljava/lang/String;)[Ljava/lang/String;");
    if (method == nullptr) {
        env->DeleteGlobalRef(global);
        return false;
    }
    proxyResolverVm = vm;
    proxyResolverClass = global;
    proxyResolverMethod = method;
    return true;
}

static size_t resolveProxyHost(void *, MTString hostname, uint16_t, MTProxyResolvedAddress *answers, size_t capacity) {
    if (proxyResolverVm == nullptr || proxyResolverMethod == nullptr || hostname.data == nullptr ||
        hostname.length == 0 || hostname.length > 253 || answers == nullptr || capacity == 0) return 0;
    // DNS names are ASCII/punycode at this boundary; do not interpret an invalid byte sequence
    // as modified UTF-8. The unchanged system resolver remains available.
    std::string name((const char *) hostname.data, hostname.length);
    for (unsigned char ch : name) if (ch <= 32 || ch >= 127) return 0;
    JNIEnv *env = nullptr;
    bool attached = false;
    jint result = proxyResolverVm->GetEnv((void **) &env, JNI_VERSION_1_6);
    if (result == JNI_EDETACHED) {
        if (proxyResolverVm->AttachCurrentThread(&env, nullptr) != JNI_OK) return 0;
        attached = true;
    } else if (result != JNI_OK || env == nullptr) {
        return 0;
    }
    size_t count = 0;
    if (env->PushLocalFrame(8) == JNI_OK) {
        jstring host = env->NewStringUTF(name.c_str());
        jobjectArray values = host == nullptr ? nullptr :
            (jobjectArray) env->CallStaticObjectMethod(proxyResolverClass, proxyResolverMethod, host);
        if (!env->ExceptionCheck() && values != nullptr) {
            jsize size = env->GetArrayLength(values);
            for (jsize i = 0; i < size && count < capacity && i < 16; i++) {
                jstring value = (jstring) env->GetObjectArrayElement(values, i);
                if (env->ExceptionCheck()) break;
                if (value == nullptr) continue;
                const char *text = env->GetStringUTFChars(value, nullptr);
                if (text != nullptr) {
                    MTProxyResolvedAddress parsed{};
                    if (inet_pton(AF_INET, text, parsed.bytes) == 1) parsed.family = 4;
                    else if (inet_pton(AF_INET6, text, parsed.bytes) == 1) parsed.family = 6;
                    if (parsed.family != 0) answers[count++] = parsed;
                    env->ReleaseStringUTFChars(value, text);
                }
                env->DeleteLocalRef(value);
                if (env->ExceptionCheck()) break;
            }
        }
        // Do not reveal a configured proxy hostname in logs and never pass a partial JNI failure.
        if (env->ExceptionCheck()) {
            env->ExceptionClear();
            count = 0;
        }
        env->PopLocalFrame(nullptr);
    } else if (env->ExceptionCheck()) {
        env->ExceptionClear();
    }
    if (attached) proxyResolverVm->DetachCurrentThread();
    return count;
}
#endif

EngineHost::EngineHost() {
    // 0: the engine's own count of reactor threads (main sessions on the first, workers spread over the others).
#ifdef ANDROID
    if (proxyResolverVm == nullptr || proxyResolverMethod == nullptr) {
        mtEngine = nullptr; // JNI registration/ABI mismatch must not silently disable the compatibility path.
    } else {
        mtEngine = mt_engine_create_with_proxy_resolver(0, this, onEvent, onLog, resolveProxyHost);
    }
#else
    mtEngine = mt_engine_create(0, this, onEvent, onLog);
#endif
}

uint64_t EngineHost::createSession(int32_t instanceNum, const MTSessionSetup &setup) {
    std::lock_guard<std::recursive_mutex> lock(mutex);
    uint64_t session = mt_session_create(mtEngine, &setup);
    if (session != 0) {
        owners[session] = instanceNum;
    }
    return session;
}

void EngineHost::destroySession(uint64_t session) {
    {
        std::lock_guard<std::recursive_mutex> lock(mutex);
        owners.erase(session);
    }
    mt_session_destroy(mtEngine, session);
}

void EngineHost::setNetwork(bool available, int32_t type) {
    std::lock_guard<std::recursive_mutex> lock(mutex);
    if (networkKnown && networkAvailable == available && networkType == type) {
        return;
    }
    bool reset = available && networkKnown && (!networkAvailable || networkType != type);
    networkKnown = true;
    networkAvailable = available;
    networkType = type;
    mt_engine_set_network_available(mtEngine, (uint8_t) available);
    if (reset) {
        // tgnet and MtProtoKit drop their connections on a network change; the engine's sessions reconnect.
        mt_engine_reset_connections(mtEngine);
    }
}

uint64_t EngineHost::nextRequestId() {
    return mt_engine_next_request_id(mtEngine);
}

void EngineHost::onEvent(void *context, MTSessionHandle session, const MTEvent *event) {
    auto host = (EngineHost *) context;
    int32_t instanceNum;
    {
        std::lock_guard<std::recursive_mutex> lock(host->mutex);
        auto iter = host->owners.find(session);
        if (iter == host->owners.end()) {
            if (event->payload != nullptr) {
                mt_buffer_free(event->payload);
            }
            return;
        }
        instanceNum = iter->second;
    }
    auto copy = std::make_shared<EngineEvent>();
    copy->kind = event->kind;
    copy->requestId = event->request_id;
    copy->code = event->code;
    copy->flags = event->flags;
    if (event->text.data != nullptr) {
        copy->text.assign(event->text.data, event->text.length);
    }
    if (event->text2.data != nullptr) {
        copy->text2.assign(event->text2.data, event->text2.length);
    }
    copy->payload = event->payload;
    copy->value1 = event->value1;
    copy->value2 = event->value2;
    copy->integer1 = event->integer1;
    copy->integer2 = event->integer2;
    if (event->salts != nullptr && event->salt_count > 0) {
        copy->salts.assign(event->salts, event->salts + event->salt_count);
    }
    ConnectionsManager &manager = ConnectionsManager::getInstance(instanceNum);
    manager.scheduleTask([&manager, session, copy] {
        manager.onEngineEvent(session, *copy);
    });
}

void EngineHost::onLog(void *context, int32_t level, MTString message) {
    if (!LOGS_ENABLED) {
        return;
    }
    int length = (int) message.length;
    switch (level) {
        case 0:
            DEBUG_E("mtproto-engine: %.*s", length, message.data);
            break;
        case 1:
            DEBUG_W("mtproto-engine: %.*s", length, message.data);
            break;
        default:
            DEBUG_D("mtproto-engine: %.*s", length, message.data);
            break;
    }
}
