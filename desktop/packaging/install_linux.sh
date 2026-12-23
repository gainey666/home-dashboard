#!/bin/sh
# One-time setup on Ubuntu, Debian or Raspberry Pi OS (x86_64 or aarch64) from the unpacked portable folder:
#   tar xzf HomeDashboard-portable-1.0.0.tar.gz && cd HomeDashboard && ./install_linux.sh
set -e
HERE=$(cd "$(dirname "$0")" && pwd)
SUDO=""; [ "$(id -u)" -ne 0 ] && SUDO="sudo"
JAVA=${HOME_DASHBOARD_JAVA:-java}

# Is there a Java 17 or newer that can open a window? The "-headless" packages come without libawt_xawt.so.
java_ok() {
    info=$("$JAVA" -XshowSettings:properties -version 2>&1) || return 1
    version=$(printf '%s\n' "$info" | sed -n 's/^ *java\.specification\.version = //p')
    java_home=$(printf '%s\n' "$info" | sed -n 's/^ *java\.home = //p')
    [ "${version%%.*}" -ge 17 ] 2>/dev/null && [ -e "$java_home/lib/libawt_xawt.so" ]
}

if command -v apt-get >/dev/null 2>&1; then
    $SUDO apt-get update
    JRE=""
    if java_ok; then
        echo "Java $version is there already."
    else
        # The first one this system offers (-s only tries it out). Debian 13 and the Raspberry Pi OS made from it have
        # no openjdk-17-jre, Debian 12 has no openjdk-21-jre.
        for p in openjdk-21-jre openjdk-17-jre default-jre; do
            if apt-get -s install "$p" >/dev/null 2>&1; then JRE=$p; break; fi
        done
    fi
    # libgl1/libfontconfig1: Skia. libnotify-bin: warning notifications.
    $SUDO apt-get install -y $JRE libgl1 libfontconfig1 libxrender1 libxtst6 libxi6 fonts-dejavu-core libnotify-bin
else
    echo "Not a Debian/Ubuntu system: install Java 17+ (with desktop support) and notify-send yourself." >&2
fi
if ! java_ok; then
    echo "No Java 17 or newer with desktop support found ($JAVA). Install one, then run this again." >&2
    exit 1
fi
chmod +x "$HERE/run_home_dashboard.sh"
"$HERE/run_home_dashboard.sh" --install-launcher
echo "Done. Start 'Home Dashboard' from the application menu, or run $HERE/run_home_dashboard.sh"
