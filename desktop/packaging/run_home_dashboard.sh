#!/bin/sh
# Home Dashboard on Linux (Ubuntu x86_64, Raspberry Pi / aarch64). Needs a Java 17+ runtime WITH desktop support
# (`sudo apt install openjdk-21-jre`, not -headless; Debian 12 has openjdk-17-jre instead). ./install_linux.sh does
# that and adds the menu launcher.
#
#   ./run_home_dashboard.sh                      normal window
#   ./run_home_dashboard.sh --install-launcher   adds Home Dashboard to the application menu
#
# Environment: HOME_DASHBOARD_JAVA=<java>  HOME_DASHBOARD_RENDER=software  HOME_DASHBOARD_HOME=<data dir>
HERE=$(cd "$(dirname "$0")" && pwd)
JAVA=${HOME_DASHBOARD_JAVA:-java}

write_launcher() {
    target=$1
    mkdir -p "$(dirname "$target")"
    {
        echo "[Desktop Entry]"
        echo "Type=Application"
        echo "Name=Home Dashboard"
        echo "Comment=Clock, weather, alerts, tropics, news"
        echo "Exec=\"$HERE/run_home_dashboard.sh\""
        echo "Icon=$HERE/home-dashboard.png"
        echo "Terminal=false"
        echo "Categories=Utility;"
        echo "StartupWMClass=homedashboard-desktop-MainKt"
    } > "$target"
    chmod +x "$target"
    echo "wrote $target"
}

case "$1" in
    --install-launcher) write_launcher "${XDG_DATA_HOME:-$HOME/.local/share}/applications/home-dashboard.desktop"; exit 0 ;;
esac

if ! command -v "$JAVA" >/dev/null 2>&1; then
    echo "Home Dashboard needs Java 17 or newer:  sudo apt install openjdk-21-jre   (Debian 12: openjdk-17-jre)" >&2
    exit 1
fi
OPTS=""
[ "$HOME_DASHBOARD_RENDER" = "software" ] && OPTS="-Dskiko.renderApi=SOFTWARE"
exec "$JAVA" -Xms16m -Xmx256m -Xss512k -XX:+UseSerialGC -XX:TieredStopAtLevel=1 -XX:ReservedCodeCacheSize=48m \
    -XX:MaxMetaspaceSize=128m -XX:MinHeapFreeRatio=10 -XX:MaxHeapFreeRatio=30 \
    -Dfile.encoding=UTF-8 -Dawt.useSystemAAFontSettings=on $OPTS \
    -cp "$HERE/lib/*" homedashboard.desktop.MainKt "$@"
