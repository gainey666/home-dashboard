#!/bin/sh
# One-time setup on Ubuntu 24.04 (x86_64 or aarch64 / Raspberry Pi) from the unpacked portable folder:
#   tar xzf HomeDashboard-portable-1.0.0.tar.gz && cd HomeDashboard && ./install_linux.sh
set -e
HERE=$(cd "$(dirname "$0")" && pwd)
SUDO=""; [ "$(id -u)" -ne 0 ] && SUDO="sudo"
if command -v apt-get >/dev/null 2>&1; then
    $SUDO apt-get update
    # openjdk-17-jre (not -headless): AWT. libgl1/libfontconfig1: Skia. libnotify-bin: warning notifications.
    $SUDO apt-get install -y openjdk-17-jre libgl1 libfontconfig1 libxrender1 libxtst6 libxi6 fonts-dejavu-core libnotify-bin
else
    echo "Not a Debian/Ubuntu system: install Java 17+ (with desktop support) and notify-send yourself." >&2
fi
chmod +x "$HERE/run_home_dashboard.sh"
"$HERE/run_home_dashboard.sh" --install-launcher
echo "Done. Start 'Home Dashboard' from the application menu, or run $HERE/run_home_dashboard.sh"
