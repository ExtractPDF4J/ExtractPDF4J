#!/bin/sh
# Synthetic fault injection for loopback CI only. Not a real OCR provider.
# Metadata probes remain genuine; the first recognition call blocks beyond the test deadline.
case "${1:-}" in
  --version|-v|--list-langs) exec /usr/bin/tesseract "$@" ;;
esac
# The marker is inside the disposable validation container, not a real upload directory.
if (set -C; : > /tmp/extractpdf4j-slow-fixture-invoked) 2>/dev/null; then
  exec sleep 60
fi
exec /usr/bin/tesseract "$@"
