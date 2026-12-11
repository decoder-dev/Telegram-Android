package org.telegram.tgnet;

/**
 * MTProto service constructors that sometimes reach the Java updates parser.
 * They are not {@code Updates}. Parsing them as one throws
 * {@code can't parse magic ... in TLRPC$Updates} and drops the packet.
 */
public final class ServiceMessageConstructors {

    /** rpc_result */
    public static final int RPC_RESULT = 0xf35c6d01;
    /** rpc_answer_dropped_running */
    public static final int RPC_ANSWER_DROPPED_RUNNING = 0xcd78e586;
    /** Kept in the ignore list next to the two constructors above; not an Updates type. */
    public static final int IGNORED_SERVICE = 0xd18be2ef;

    private ServiceMessageConstructors() {}

    public static boolean isServiceConstructor(int constructor) {
        return constructor == RPC_RESULT
            || constructor == RPC_ANSWER_DROPPED_RUNNING
            || constructor == IGNORED_SERVICE;
    }
}
