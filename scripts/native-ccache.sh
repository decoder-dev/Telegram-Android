#!/usr/bin/env bash
# CMake C/C++ launcher only. Credentials are Java BuildConfig/signing inputs and
# must never flow into compiler-cache subprocesses.
set -euo pipefail
unset TELEGRAM_API_ID TELEGRAM_API_HASH BANANAGRAM_RELEASE_KEYSTORE \
  BANANAGRAM_RELEASE_KEYSTORE_BASE64 BANANAGRAM_RELEASE_STORE_PASSWORD \
  BANANAGRAM_RELEASE_KEY_ALIAS BANANAGRAM_RELEASE_KEY_PASSWORD KEYSTORE_BASE64
exec /usr/bin/ccache "$@"
