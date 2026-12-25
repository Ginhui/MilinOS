#!/system/bin/sh
# Called in a subshell before a cold start. Never patch an unknown session.
set -eu
[ "$(getprop ro.product.device)" = yingtian ] || exit 0
[ "$(getprop ro.product.model)" = M367FC ] || exit 0
dir=/data/local/anland-root/var/lib/milin-trial
[ "$(readlink -f "$dir")" = "$dir" ] || exit 1
cd "$dir"
[ -f session.sh ] && [ ! -L session.sh ] || exit 1
digest() { sha256sum "$1" | cut -d " " -f 1; }
old=$(digest session.sh)
target=f9b9d8919bf4ad7712404a8ed36251ac68b2af21765c124f1c8453ad1772437b
case "$old" in
    "$target") exit 0 ;;
    bd4e5b6d80e372f0f9821d3a62af6021c18171336c9d04d16e95ecf96feebed5) from=11 ;;
    1d6a334db8f51a698b74c7193703f81469de2d55bd438f464ff3db90d1a732a9) from=24 ;;
    *) echo "Custom session preserved. Skipping 1.0 defaults." >&2; exit 0 ;;
esac
# All outputs must match the known, tested bytes before atomic replacement.
umask 077
tmp=$(mktemp ./session-update.XXXXXX)
trap 'rm -f "$tmp"' EXIT
{
    head -n 10 session.sh
    cat <<'MILIN_DRM'
# Session-private DRM for yingtian. Never change the Android node.
test -n "${ORIGINAL_NS:-}"
test "$(readlink /proc/self/ns/mnt)" != "$ORIGINAL_NS"
test -r /proc/self/mountinfo
if grep -q " shared:" /proc/self/mountinfo; then exit 82; else test "$?" = 1; fi
test "$(readlink /dev/dri)" = /dev/host/dri
test -c /dev/host/dri/card0
test "$(stat -Lc %t:%T /dev/host/dri/card0)" = e2:0
mount -t tmpfs -o size=64k,mode=0755,nosuid,noexec tmpfs /dev/host/dri
test ! -e /dev/host/dri/card0
mknod -m 0600 /dev/host/dri/card0 c 226 0
chown 70001:70001 /dev/host/dri/card0
/usr/bin/setpriv --reuid=70001 --regid=70001 --clear-groups --no-new-privs --bounding-set=-all /usr/bin/python3 -I -B -c "import os; os.close(os.open('/dev/dri/card0',os.O_RDWR)); print('MILIN_DRM_PRIVATE_OK')"
MILIN_DRM
    sed -n "${from},\$p" session.sh | sed '$d'
    cat <<'MILIN_KWIN'
# Respect an explicit KWin preference, including false. Run as the desktop user.
setpriv --reuid=70001 --regid=70001 --clear-groups --no-new-privs --bounding-set=-all env -i HOME=/home/milin PATH=/usr/bin:/bin XDG_RUNTIME_DIR=/run/user/70001 /bin/sh -c '
    value=$(kreadconfig6 --file kwinrc --group Windows --key BorderlessMaximizedWindows --default unset) || exit 1
    if [ "$value" = unset ]; then
        kwriteconfig6 --file kwinrc --group Windows --key BorderlessMaximizedWindows --type bool true
    fi
' || echo "MilinOS: unable to set KWin maximization default" >&2
MILIN_KWIN
    tail -n 1 session.sh
} > "$tmp"
[ "$(digest "$tmp")" = "$target" ] || exit 1
chmod 0755 "$tmp"
backup="session.sh.before-$old"
if [ ! -e "$backup" ]; then
    ln session.sh "$backup"
fi
[ ! -L "$backup" ] && [ "$(digest "$backup")" = "$old" ] || exit 1
[ "$(digest session.sh)" = "$old" ] || exit 1
mv -f "$tmp" session.sh
