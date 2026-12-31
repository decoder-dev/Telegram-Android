#!/usr/bin/env python3
"""Run the unregistered-client smoke suite on an explicitly selected emulator."""
import argparse
import io
import hashlib
import json
from pathlib import Path
from android_qa_evidence import successful_tests, instrumentation_completed, voice_passed, VARIANT_TEST_IDS, SIGNATURE_TEST_IDS, REMAINDER_TEST_COUNT
import re
import shutil
import subprocess
import tarfile
import time

parser = argparse.ArgumentParser()
parser.add_argument('--serial', required=True)
parser.add_argument('--app-apk', type=Path, help='Exact debug app APK; required when several variants exist locally')
parser.add_argument('--test-apk', type=Path, help='Matching instrumentation APK')
parser.add_argument('--voice-probe', action='store_true', help='Download the public English model and decode a public Opus fixture')
parser.add_argument('--no-screenshots', action='store_true', help='Run the same UI assertions without saving rendered frames')
parser.add_argument('--expected-api', type=int)
parser.add_argument('--expected-page-size', type=int)
parser.add_argument('--output-dir', type=Path, default=Path('build/banana-smoke'))
args = parser.parse_args()
if not re.fullmatch(r'emulator-\d+', args.serial):
    parser.error('Use a fresh Android emulator; this suite must not run on a personal phone')
adb = shutil.which('adb')
if not adb:
    parser.error('Add Android SDK platform-tools to PATH')
root = Path(__file__).resolve().parents[1]
if args.output_dir.exists() and any(args.output_dir.iterdir()):
    parser.error("Use an empty --output-dir; stale QA evidence is not admissible")
args.output_dir.mkdir(parents=True, exist_ok=True)


def run(*command, timeout=180):
    result = subprocess.run([adb, '-s', args.serial, *command], cwd=root, text=True,
                            stdout=subprocess.PIPE, stderr=subprocess.STDOUT, timeout=timeout)
    if result.returncode:
        raise SystemExit(result.stdout)
    return result.stdout


def service_ready(name):
    try:
        return 'found' in run('shell', 'service', 'check', name, timeout=30)
    except (SystemExit, subprocess.TimeoutExpired):
        return False


def wait_for_system(timeout=180):
    # Boot can report completion while system_server is still restarting ("Can't find service:
    # activity"); every later step needs the activity, package and storage services.
    deadline = time.monotonic() + timeout
    while time.monotonic() < deadline:
        try:
            booted = run('shell', 'getprop', 'sys.boot_completed', timeout=30).strip() == '1'
        except (SystemExit, subprocess.TimeoutExpired):
            booted = False
        if booted and service_ready('activity') and service_ready('package') and service_ready('mount'):
            return True
        time.sleep(5)
    print(f'System services were still not ready after {timeout} seconds')
    return False


def hide_system_error_dialogs():
    # A slow emulator's own launcher can ANR; its "isn't responding" dialog takes window focus
    # from the app under test and fails focus-dependent UI checks that have nothing to do with it.
    try:
        run('shell', 'settings', 'put', 'global', 'hide_error_dialogs', '1', timeout=30)
    except (SystemExit, subprocess.TimeoutExpired) as error:
        print(f'Could not hide system error dialogs, continuing: {error}')


wait_for_system()
hide_system_error_dialogs()
device = {
    'api': int(run('shell', 'getprop', 'ro.build.version.sdk').strip()),
    'page_size': int(run('shell', 'getconf', 'PAGE_SIZE').strip()),
    'release': run('shell', 'getprop', 'ro.build.version.release').strip(),
}
(args.output_dir / 'device-info.json').write_text(json.dumps(device, indent=2) + '\n')
if args.expected_api is not None and device['api'] != args.expected_api:
    raise SystemExit(f'Wrong emulator API: {device}')
if args.expected_page_size is not None and device['page_size'] != args.expected_page_size:
    raise SystemExit(f'Wrong emulator page size: {device}')
print(f'Verified emulator: {device}')


build_dirs = [root / 'build']
build_dirs.extend(path / 'build' for path in root.iterdir()
                   if path.is_dir() and (path / 'build').is_dir())
all_apks = sorted({apk for build_dir in build_dirs if build_dir.is_dir()
                   for apk in build_dir.rglob('*.apk')})
build_roots = ', '.join(str(path.relative_to(root)) for path in build_dirs)
app_apks = [path for path in all_apks
            if 'androidtest' not in path.name.lower()
            and 'androidtest' not in str(path.relative_to(root)).lower()]
test_apks = [path for path in all_apks
             if 'androidtest' in path.name.lower()
             or 'androidtest' in str(path.relative_to(root)).lower()]
if args.app_apk is not None:
    app_apks = [args.app_apk.resolve()]
if args.test_apk is not None:
    test_apks = [args.test_apk.resolve()]
for path in app_apks + test_apks:
    if not path.is_file():
        raise SystemExit(f'APK does not exist: {path}')
if len(app_apks) != 1:
    candidates = ', '.join(str(path.relative_to(root)) for path in all_apks) or 'none found'
    raise SystemExit(f'Expected exactly one standalone app APK under build dirs ({build_roots}); found: {candidates}')
if len(test_apks) != 1:
    candidates = ', '.join(str(path.relative_to(root)) for path in test_apks) or 'none found'
    raise SystemExit(f'Expected exactly one standalone instrumentation APK under build dirs ({build_roots}); found: {candidates}')
def file_sha256(path):
    with path.open("rb") as f:
        return hashlib.file_digest(f, "sha256").hexdigest()

provenance = {
    "commit": subprocess.check_output(["git", "rev-parse", "HEAD"], cwd=root, text=True).strip(),
    "app_sha256": file_sha256(app_apks[0]),
    "test_sha256": file_sha256(test_apks[0]),
}
(args.output_dir / "provenance.json").write_text(json.dumps(provenance, indent=2) + "\n")

def install(apk):
    # Slow emulator images can drop the streamed install ("Failure calling service package:
    # Broken pipe") while system_server is still settling. Wait for the package service and retry.
    for attempt in range(1, 4):
        deadline = time.monotonic() + 120
        while not service_ready('package') and time.monotonic() < deadline:
            time.sleep(5)
        try:
            return run('install', '-t', '-r', str(apk))
        except (SystemExit, subprocess.TimeoutExpired) as error:
            installation.append(f'Attempt {attempt} for {apk.name} failed: {error}')
            if attempt == 3:
                raise
            time.sleep(10)


installation = []
try:
    for apk in (app_apks[0], test_apks[0]):
        installation.append(install(apk))
except (SystemExit, subprocess.TimeoutExpired) as error:
    installation.append(str(error))
    (args.output_dir / 'installation.log').write_text('\n'.join(installation))
    try:
        (args.output_dir / 'logcat.log').write_text(run('logcat', '-d', '-t', '4000', '-v', 'threadtime'))
    except (SystemExit, subprocess.TimeoutExpired) as diagnostic_error:
        (args.output_dir / 'logcat-error.log').write_text(str(diagnostic_error))
    raise SystemExit('APK installation failed before tests started; see installation.log and logcat.log')
(args.output_dir / 'installation.log').write_text('\n'.join(installation))
PACKAGE = 'org.telegram.messenger.web'
SCREENS = f'/sdcard/Android/data/{PACKAGE}/files/banana-smoke'


def shell_or_app(*command, timeout=60):
    # Newer images can deny the shell user access to an app's Android/data folder. The debug
    # APK is debuggable, so fall back to running the same command as the app itself.
    for prefix in ((), ('run-as', PACKAGE)):
        result = subprocess.run([adb, '-s', args.serial, 'shell', *prefix, *command], cwd=root,
                                stdout=subprocess.PIPE, stderr=subprocess.STDOUT, timeout=timeout)
        if not result.returncode:
            return True, result.stdout
    return False, result.stdout


def clear_screens():
    cleared, output = shell_or_app('rm', '-rf', SCREENS)
    if not cleared:
        raise SystemExit(f'Could not remove old screenshots: {output.decode(errors="replace").strip()}')


def pull_screens(destination=None):
    if destination is None:
        destination = args.output_dir / 'screens'
    pull = subprocess.run([adb, '-s', args.serial, 'pull', SCREENS, str(destination)], cwd=root, text=True,
                          stdout=subprocess.PIPE, stderr=subprocess.STDOUT, timeout=60)
    if not pull.returncode:
        return True, pull.stdout
    archive = subprocess.run([adb, '-s', args.serial, 'exec-out', 'run-as', PACKAGE, 'tar', '-cf', '-',
                              '-C', SCREENS, '.'], cwd=root, stdout=subprocess.PIPE,
                             stderr=subprocess.PIPE, timeout=120)
    if archive.returncode or not archive.stdout:
        return False, pull.stdout + '\nrun-as fallback: ' + archive.stderr.decode(errors='replace')
    destination.mkdir(parents=True, exist_ok=True)
    with tarfile.open(fileobj=io.BytesIO(archive.stdout)) as screens:
        # Only plain PNG files written by the suite are expected; never trust archive paths.
        for member in screens.getmembers():
            name = Path(member.name).name
            if member.isfile() and name.endswith('.png'):
                (destination / name).write_bytes(screens.extractfile(member).read())
    return True, pull.stdout + '\nCollected screenshots through run-as\n'


clear_screens()
SUITE = ('org.telegram.banana.MediaConversionAndroidTest,org.telegram.banana.VideoEngineAndroidTest,'
         'org.telegram.banana.SessionBackupAndroidTest,org.telegram.banana.BananaSmokeTest,'
         'org.telegram.banana.HistoryDatabaseTest,org.telegram.banana.HistoryCaptureTest,'
         'org.telegram.banana.RegexEngineTest,org.telegram.banana.FilterRulesTest,'
         'org.telegram.banana.VoipAudioDevicesTest,org.telegram.banana.SelectionFilterMenuTest,'
         'org.telegram.banana.ForwardWaiterTest,org.telegram.banana.ArchiveLockPersistenceTest,'
         'org.telegram.banana.BookmarkPreferencesTest,'
         'org.telegram.banana.ProfileIdTest,org.telegram.banana.GhostScheduleTest,'
         'org.telegram.banana.PollPreviewTest,org.telegram.banana.MentionPingTest,'
         'org.telegram.banana.AudioRecordingTest,org.telegram.banana.GiftHistoryTest,'
         'org.telegram.banana.AccountLifecycleTest,org.telegram.banana.GalleryExportTest,'
         'org.telegram.banana.PrivateUriTest,org.telegram.banana.VideoDownloadLifecycleTest,'
         'org.telegram.banana.CacheImportTest,org.telegram.banana.BotDownloadsTest,'
         'org.telegram.banana.ChatAdapterViewTypesTest,org.telegram.banana.StickerListViewTest,'
         'org.telegram.banana.GlassGlareTest,org.telegram.banana.BananaGlassBackdropTest,'
         'org.telegram.banana.WidgetFrameNodeTest,org.telegram.banana.WidgetResourceLifetimeTest,'
         'org.telegram.banana.GlassLifecycleTest,'
         'org.telegram.messenger.banana.HistoryEvictionTest,'
         'org.telegram.banana.Official135MigrationTest,org.telegram.banana.Official135FeatureTest,'
         'org.telegram.banana.DialogSignatureFixtureTest')


SETTINGS_TEST = ('org.telegram.banana.BananaSmokeTest#settingsRenderAndToggleIndependentlyForEachAccount,'
                 'org.telegram.banana.Official135FeatureTest#officialMessageStylePickerPersistsAndIsAccessibleInEveryPalette')
RUNNER = 'org.telegram.messenger.web.test/androidx.test.runner.AndroidJUnitRunner'


def run_instrumentation(classes, *, excluded=None, variant=None):
    command = ['shell', 'am', 'instrument', '-w', '-r', '-e', 'class', classes]
    if excluded:
        command.extend(['-e', 'notClass', excluded])
    if variant is not None:
        command.extend(['-e', 'banana_settings_variant', variant])
    if args.no_screenshots:
        command.extend(['-e', 'banana_capture_screenshots', 'false'])
    command.append(RUNNER)
    try:
        # The previous shard's app process/HWUI context must not survive into the
        # next actual UI case. Fresh unsigned fixture settings restore locally.
        run('shell', 'am', 'force-stop', PACKAGE, timeout=30)
        return run(*command, timeout=1200), False
    except SystemExit as error:
        return str(error), True
    except subprocess.TimeoutExpired as error:
        result = error.stdout or ''
        if isinstance(result, bytes):
            result = result.decode(errors='replace')
        return result + f'\nInstrumentation timed out: {error}\n', True


def suite_passed(result, failed, *, expected, variant=False):
    count = re.findall(r'OK \((\d+) tests?\)', result)
    passed = successful_tests(result)
    unique = set(passed)
    return (not failed and instrumentation_completed(result) and count == [str(expected)] and
            len(passed) == len(unique) == expected and 'FAILURES!!!' not in result and
            (unique == VARIANT_TEST_IDS if variant else not unique & VARIANT_TEST_IDS and SIGNATURE_TEST_IDS <= unique))


def record_host_memory(label):
    meminfo = Path('/proc/meminfo')
    if not meminfo.is_file():
        return
    with (args.output_dir / 'host-memory.log').open('a') as report:
        print(label, file=report)
        for line in meminfo.read_text().splitlines():
            if line.startswith(('MemAvailable:', 'SwapFree:')):
                print(line, file=report)
        processes = subprocess.run(
            ['ps', '-eo', 'pid,rss,comm', '--sort=-rss'], text=True, capture_output=True,
        )
        print('\n'.join(processes.stdout.splitlines()[:8]), file=report)


def record_instrumentation_progress(label, result=None):
    # Partial diagnostics only; acceptance still requires instrumentation.log and every
    # exact screenshot/voice record. Keep completed shards if the outer CI deadline expires.
    with (args.output_dir / 'instrumentation-progress.log').open('a') as report:
        print(f'--- {label} ---', file=report)
        if result is not None:
            print(result, file=report)


def run_suite():
    # Exercise each real shader/settings scenario in a fresh process on every
    # supported API. On API33 the SwiftShader host renderer crashed after 106
    # tests when opening the final style preview; do not accumulate that state.
    variants = ('en:1', 'en:0', 'en:2', 'en:3', 'ru:0', 'ru:1', 'ru:2', 'ru:3')
    output = []
    for variant in variants:
        print(f'Running settings variant {variant}', flush=True)
        record_host_memory(f'before settings {variant}')
        record_instrumentation_progress(f'Starting settings {variant}')
        result, failed = run_instrumentation(SETTINGS_TEST, variant=variant)
        record_instrumentation_progress(f'Settings {variant} result', result)
        record_host_memory(f'after settings {variant}')
        output.append(f'--- settings {variant} ---\n{result}')
        if not suite_passed(result, failed, expected=2, variant=True):
            return '\n'.join(output), True
    record_instrumentation_progress('Starting remaining tests')
    result, failed = run_instrumentation(SUITE, excluded=SETTINGS_TEST)
    record_instrumentation_progress('Remaining tests result', result)
    output.append(f'--- remaining tests ---\n{result}')
    return '\n'.join(output), not suite_passed(result, failed, expected=REMAINDER_TEST_COUNT)


logcat_stream_path = args.output_dir / 'logcat-stream.log'
logcat_stream_file = logcat_stream_path.open('w')
logcat_stream = subprocess.Popen(
    [adb, '-s', args.serial, 'logcat', '-v', 'threadtime', '*:W'],
    cwd=root, stdout=logcat_stream_file, stderr=subprocess.STDOUT,
)


def stop_logcat_stream():
    if logcat_stream.poll() is None:
        logcat_stream.terminate()
        try:
            logcat_stream.wait(timeout=10)
        except subprocess.TimeoutExpired:
            logcat_stream.kill()
            logcat_stream.wait(timeout=10)
    logcat_stream_file.close()


output, instrumentation_failed = run_suite()
if instrumentation_failed:
    # Swiftshader emulators occasionally miss a synthesized tap or a viewer close. Keep the first
    # attempt's evidence, reset the app to the fresh unsigned state and run the suite once more.
    (args.output_dir / 'instrumentation-attempt1.log').write_text(output)
    try:
        first_attempt_logcat = run('logcat', '-d', '-t', '4000', '-v', 'threadtime', timeout=15)
    except (SystemExit, subprocess.TimeoutExpired) as error:
        first_attempt_logcat = f'Unable to query live logcat: {error}\n'
    if logcat_stream_path.exists():
        first_attempt_logcat += '\n--- Captured warnings and errors ---\n' + logcat_stream_path.read_text(errors='replace')[-500000:]
    (args.output_dir / 'logcat-attempt1.log').write_text(first_attempt_logcat)
    # Keep actual first-attempt visuals BEFORE clearing the app. They are
    # diagnostics only, never part of the final required screens/ inventory.
    if not args.no_screenshots:
        try:
            first_pulled, first_pull_log = pull_screens(args.output_dir / 'screens-attempt1')
            (args.output_dir / 'screenshots-attempt1.log').write_text(
                f'Collected first-attempt diagnostic screenshots: {first_pulled}\n' + first_pull_log)
        except (OSError, ValueError, tarfile.TarError, subprocess.TimeoutExpired, SystemExit) as error:
            (args.output_dir / 'screenshots-attempt1.log').write_text(f'First-attempt screenshot collection unavailable: {error}\n')
    if not service_ready('activity') and not wait_for_system():
        stop_logcat_stream()
        (args.output_dir / 'instrumentation.log').write_text(output)
        raise SystemExit('Emulator is unavailable after instrumentation; see host and device diagnostics')
    print('Android smoke suite failed on the first attempt; retrying once from a cleared app state')
    wait_for_system()
    hide_system_error_dialogs()
    # Close a system dialog that is already on screen; the setting only stops new ones.
    try:
        run('shell', 'am', 'broadcast', '-a', 'android.intent.action.CLOSE_SYSTEM_DIALOGS', timeout=30)
    except (SystemExit, subprocess.TimeoutExpired):
        pass
    try:
        installed = 'package:' in run('shell', 'pm', 'path', PACKAGE, timeout=60)
    except (SystemExit, subprocess.TimeoutExpired):
        installed = False
    if installed:
        try:
            run('shell', 'am', 'force-stop', PACKAGE)
            run('shell', 'pm', 'clear', PACKAGE)
        except (SystemExit, subprocess.TimeoutExpired):
            installed = False
            wait_for_system()
    if not installed:
        # A system_server restart during the first attempt can leave the app without its data
        # directory or unregistered; install both APKs again instead of failing on cleanup.
        for apk in (app_apks[0], test_apks[0]):
            installation.append(install(apk))
        (args.output_dir / 'installation.log').write_text('\n'.join(installation))
    clear_screens()
    output, instrumentation_failed = run_suite()
    output = '[retry: first attempt failed, see instrumentation-attempt1.log]\n' + output
(args.output_dir / 'instrumentation.log').write_text(output)
# Android's instrumentation runner may terminate its own process and return a short
# "Process crashed" result without forwarding the Java exception to stdout. Preserve
# recent system logs before attempting screenshot collection so CI failures are diagnosable.
try:
    logcat = run('logcat', '-d', '-t', '4000', '-v', 'threadtime', timeout=15)
except (SystemExit, subprocess.TimeoutExpired) as error:
    logcat = f'Unable to query final logcat: {error}\n'
stop_logcat_stream()
if logcat_stream_path.exists():
    logcat += '\n--- Captured warnings and errors ---\n' + logcat_stream_path.read_text(errors='replace')[-500000:]
(args.output_dir / 'logcat.log').write_text(logcat)
# Preserve visual diagnostics even when another test in the same run fails.
if args.no_screenshots:
    pulled, pull_log = True, 'Screenshot capture disabled; the full UI navigation and assertions still ran.\n'
else:
    pulled, pull_log = pull_screens()
(args.output_dir / 'screenshots.log').write_text(pull_log)
if instrumentation_failed:
    print(output)
    print('\n--- Recent Android logcat ---\n')
    print(logcat[-30000:])
    raise SystemExit('Android smoke checks failed')
if not pulled:
    raise SystemExit('Tests passed but their screenshots could not be collected; see screenshots.log')
print('Android smoke checks passed: media conversions, native player/history/filters, account isolation and headless Bluetooth setup')

if args.voice_probe:
    voice = run('shell', 'am', 'instrument', '-w', '-r', '-e', 'banana_voice_probe', 'YES',
                '-e', 'class', 'org.telegram.banana.OfflineVoiceTest',
                'org.telegram.messenger.web.test/androidx.test.runner.AndroidJUnitRunner', timeout=600)
    (args.output_dir / 'offline-voice.log').write_text(voice)
    (args.output_dir / 'offline-voice-logcat.log').write_text(run('logcat', '-d', '-t', '2000', '-v', 'threadtime'))
    if not voice_passed(voice):
        raise SystemExit(voice)
    print('Offline Opus decoding and Vosk recognition passed')
