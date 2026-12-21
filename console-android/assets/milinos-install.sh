#!/system/bin/sh
# MilinOS 1.0 device-side installer core (prototype).
# Installs a clean rootfs/desktop + preinstalled apps from one payload archive.
# Runs as Android root (KernelSU). ROOT is / on a real device; tests use an
# isolated directory under /data/local/tmp.
set -u

say() { echo "$@"; }
die() { echo "ERROR: $*" >&2; exit 1; }

init_paths() {
  R="${1%/}"
  CONTROL="$R/data/adb/milin-desktop-1216"
  ROOTFS="$R/data/local/anland-root"
  HOME_DIR="$ROOTFS/var/lib/milin-trial/home"
  STATE="$R/data/adb/milinos/1.0"
  BACKUP_ROOT="$R/data/adb/milinos/backups"
  ANDROID_MARK="$STATE/android.env"
  SEED_MARK="$STATE/seed.env"
  CONTROL_MARK="$STATE/control.env"
  ROOTFS_MARK="$ROOTFS/.milinos-release"
}

component_hash() { sha256sum "$1" | cut -d' ' -f1; }
marker_matches() {
  [ -f "$1" ] && [ "$(sed -n '1p' "$1" 2>/dev/null)" = "$RELEASE" ] &&
    [ "$(sed -n '2p' "$1" 2>/dev/null)" = "$2" ]
}
write_marker() { printf '%s\n%s\n' "$RELEASE" "$2" > "$1"; }

cleanup_stage() {
  [ -n "${STAGE:-}" ] && [ -d "$STAGE" ] && rm -rf "$STAGE"
}
trap cleanup_stage EXIT

# ---- backup / rollback helpers --------------------------------------------
BKID=""
BK=""
APPLYING=0
ROOTFS_OLD=0
ROOTFS_FRESH=0
HOME_MOVED=0
SEED_INSTALLED=0
CONTROL_INSTALLED=0
ANDROID_INSTALLED=0

make_backup() {
  BKID="$(date +%Y%m%d-%H%M%S)-$$"
  BK="$BACKUP_ROOT/$BKID"
  mkdir -p "$BK/flags" || die "cannot create backup $BK"
  echo "$BKID" > "$BK/id"
  if [ -e "$STATE" ]; then
    cp -a "$STATE" "$BK/state.old" || die "backup state failed"
  else
    : > "$BK/state.missing"
  fi
}

backup_control() {
  if [ -e "$CONTROL" ]; then
    cp -a "$CONTROL" "$BK/control.old" || die "backup control failed"
  else
    : > "$BK/control.missing"
  fi
}

# Back up every file/symlink that a staged component will install.
# Never copy through an existing script link or chmod its referent.
android_script_target() (
  case "$2" in
    /*|../*|*/../*|*/..|./*|*/./*|*//*) exit 1 ;;
  esac
  case "$2" in
    data/local/tmp/*.sh|data/adb/modules/anland_console/*.sh) ;;
    *) exit 1 ;;
  esac
  path="$1/$2"
  [ ! -L "$path" ] || exit 1
  if [ -e "$path" ] && [ ! -f "$path" ]; then exit 1; fi
  while [ "$path" != "$1" ] && [ -n "$path" ]; do
    [ ! -L "$path" ] || exit 1
    case "$path" in */*) path="${path%/*}" ;; *) exit 1 ;; esac
  done
)
android_script_copy() (
  # Work on a private, newly allocated inode, never on the installed pathname.
  from="$1"; dest="$2"; target_root="$3"; relative="$4"
  [ ! -L "$from" ] && [ -f "$from" ] || exit 1
  android_script_target "$target_root" "$relative" || exit 1
  mkdir -p "$(dirname "$dest")" || exit 1
  scratch="$(mktemp -d "$STAGE/script.XXXXXX")" || exit 1
  [ "$(stat -c %d "$scratch")" = "$(stat -c %d "$(dirname "$dest")")" ] || exit 1
  cp -a "$from" "$scratch/new" || exit 1
  [ ! -L "$scratch/new" ] && [ -f "$scratch/new" ] || exit 1
  if [ -z "$R" ]; then
    chown -h 0:0 "$scratch/new" || exit 1
    [ "$(stat -c %u:%g "$scratch/new")" = 0:0 ] || exit 1
  fi
  chmod u+w,go-w,ug-s "$scratch/new" || exit 1
  android_script_target "$target_root" "$relative" || exit 1
  mv -f "$scratch/new" "$dest" || exit 1
)
backup_files() {
  name="$1"; stage="$2"; target="$3"
  list="$BK/$name.list"; : > "$list"
  files="$STAGE/$name.files"
  find "$stage" \( -type f -o -type l \) -print > "$files" || die "list $name failed"
  while IFS= read -r p; do
    rel="${p#"$stage"/}"
    case "$name:$rel" in
      android:*.sh)
        android_script_target "$stage" "$rel" && [ ! -L "$p" ] && [ -f "$p" ] && android_script_target "$target" "$rel" ||
          die "unsafe Android script: $rel" ;;
    esac
    printf '%s\n' "$rel" >> "$list"
    dst="$target/$rel"
    if [ -e "$dst" ] || [ -L "$dst" ]; then
      mkdir -p "$BK/$name-files/$(dirname "$rel")"
      cp -a "$dst" "$BK/$name-files/$rel" || die "backup $name/$rel failed"
    else
      mkdir -p "$BK/$name-missing/$(dirname "$rel")"
      : > "$BK/$name-missing/$rel"
    fi
  done < "$files"
}

restore_files() {
  name="$1"; target="$2"
  list="$BK/$name.list"
  [ -f "$list" ] || return 0
  while IFS= read -r rel; do
    [ -n "$rel" ] || continue
    case "$name:$rel" in
      android:*.sh)
        android_script_target "$target" "$rel" || return 1
        if [ -e "$BK/$name-missing/$rel" ]; then
          rm -f "$target/$rel" || return 1
        else
          [ ! -L "$BK/$name-files/$rel" ] && [ -f "$BK/$name-files/$rel" ] || return 1
          recovery="$(mktemp -d "$BK/restore.XXXXXX")" || return 1
          cp -a "$BK/$name-files/$rel" "$recovery/old" || return 1
          android_script_target "$target" "$rel" || return 1
          mv -f "$recovery/old" "$target/$rel" || return 1
        fi
        continue ;;
    esac
    if [ -e "$BK/$name-missing/$rel" ]; then
      rm -f "$target/$rel" || return 1
    elif [ -e "$BK/$name-files/$rel" ] || [ -L "$BK/$name-files/$rel" ]; then
      mkdir -p "$(dirname "$target/$rel")" || return 1
      cp -a "$BK/$name-files/$rel" "$target/$rel" || return 1
    fi
  done < "$list"
}

install_files() {
  name="$1"; stage="$2"; target="$3"; owner="$4"; chown_dirs="${5:-0}"
  files="$STAGE/$name.files"
  while IFS= read -r p; do
    rel="${p#"$stage"/}"
    dst="$target/$rel"
    case "$name:$rel" in
      android:*.sh)
        android_script_copy "$p" "$dst" "$target" "$rel" || die "Android script install failed: $rel"
        continue ;;
    esac
    mkdir -p "$(dirname "$dst")"
    cp -a "$p" "$dst" || die "install $name/$rel failed"
    if [ -n "$owner" ]; then chown -h "$owner" "$dst" 2>/dev/null || true; fi
  done < "$files"
  if [ -n "$owner" ] && [ "$chown_dirs" = 1 ]; then
    find "$stage" -type d -print > "$STAGE/$name.dirs" || die "list $name dirs failed"
    while IFS= read -r d; do
      [ "$d" = "$stage" ] && continue
      rel="${d#"$stage"/}"
      [ -n "$rel" ] || continue
      [ -d "$target/$rel" ] && chown "$owner" "$target/$rel" 2>/dev/null || true
    done < "$STAGE/$name.dirs"
  fi
}

install_control() {
  mkdir -p "$CONTROL"
  cp -a "$STAGE/control/." "$CONTROL/" || die "install control failed"
  chown -R 0:0 "$CONTROL" 2>/dev/null || true
}

unset STREAM_SHA  # Only cmd_apply_stream may initialize this after preflight.
CONSUMER_EXPECTED='668c09e0348bf09d7bae866c9c1fbb516586270026f54780a7d80b330ad64d74'
CONSUMER_ALLOWED='668c09e0348bf09d7bae866c9c1fbb516586270026f54780a7d80b330ad64d74'
consumer_permit() {
  consumer_seen="$(sha256sum "$1" 2>/dev/null)" || die "CONSUMER_CHECK_FAILED 无法读取 APK 指纹。"
  consumer_seen="${consumer_seen%% *}"
  case "$consumer_seen" in ''|*[!a-f0-9]*) die "CONSUMER_CHECK_FAILED APK 指纹异常。" ;; esac
  [ "${#consumer_seen}" = 64 ] || die "CONSUMER_CHECK_FAILED APK 指纹长度异常。"
}
consumer_preflight() {
  [ -z "${1%/}" ] || return 0
  [ -x /system/bin/pm ] || die "CONSUMER_CHECK_FAILED 无法检查安卓应用，已停止。"
  consumer_list="$(/system/bin/pm list packages -u --user 0 2>&1)" ||
    die "CONSUMER_CHECK_FAILED 读取应用列表失败，已停止。"
  consumer_system=0
  consumer_present=0
  consumer_action=-R
  while IFS= read -r consumer_line; do
    case "$consumer_line" in
      package:com.anland.consumer)
        consumer_present=1 ;;
      package:android) consumer_system=1 ;;
      package:|package:*[!a-zA-Z0-9_.]*)
        die "CONSUMER_CHECK_FAILED 应用列表异常，已停止。" ;;
      package:*) ;;
      *) die "CONSUMER_CHECK_FAILED 应用状态不明，已停止。" ;;
    esac
  done <<MILIN_CONSUMER_LIST
$consumer_list
MILIN_CONSUMER_LIST
  [ "$consumer_system" = 1 ] || die "CONSUMER_CHECK_FAILED 应用列表不完整，已停止。"
  unset consumer_list consumer_line consumer_system
  if [ "$consumer_present" = 1 ]; then
    consumer_path="$(/system/bin/pm path --user 0 com.anland.consumer 2>&1)" ||
      die "CONSUMER_CHECK_FAILED 已装组件或保留记录无法核验，请保留原应用和数据。"
    case "$consumer_path" in
      *[!A-Za-z0-9/:._=~+-]*) die "CONSUMER_CHECK_FAILED 不支持拆分包或异常路径。" ;;
      package:/data/app/*/base.apk) ;;
      *) die "CONSUMER_CHECK_FAILED 无法确认已装组件路径。" ;;
    esac
    consumer_permit "${consumer_path#package:}"
    case " $CONSUMER_ALLOWED " in
      *" $consumer_seen "*) consumer_action=-r ;;
      *) die "CONSUMER_CONFLICT 已装显示组件签名不兼容或版本未核验，安装已停止。请保留数据，等待迁移版。" ;;
    esac
  fi
  [ "${#CONSUMER_EXPECTED}" = 64 ] || die "CONSUMER_UNBOUND 尚未绑定已验签的正式 APK，不能安装。"
}

install_consumer_apk() {
  # Test roots (R non-empty) must not touch the Android package manager.
  [ -z "${R:-}" ] || return 0
  apk="$R/data/local/tmp/milinos-apks/com.anland.consumer.apk"
  [ -f "$apk" ] || die "CONSUMER_CHECK_FAILED 缺少显示组件。"
  consumer_permit "$apk"
  [ "$consumer_seen" = "$CONSUMER_EXPECTED" ] || die "CONSUMER_CONFLICT 待安装组件与已核验版本不同。"
  consumer_preflight /
  say "Installing com.anland.consumer ..."
  out="$(/system/bin/pm install "$consumer_action" --user 0 "$apk" 2>&1)" || die "pm install com.anland.consumer failed: $out"
  /system/bin/pm path com.anland.consumer >/dev/null 2>&1 || die "com.anland.consumer not visible after install"
}

restore_control() {
  if [ -f "$BK/control.missing" ]; then
    rm -rf "$CONTROL" || return 1
  elif [ -e "$BK/control.old" ]; then
    rm -rf "$CONTROL" || return 1
    cp -a "$BK/control.old" "$CONTROL" || return 1
  fi
}

restore_state() {
  rm -rf "$STATE" || return 1
  if [ -e "$BK/state.old" ]; then
    mkdir -p "$(dirname "$STATE")" || return 1
    cp -a "$BK/state.old" "$STATE" || return 1
  fi
}

# Keep displaced trees, even on a fresh-install rollback. Never delete the
# live tree or an existing backup home to make a failed move appear successful.
preflight_rollback() {
  [ "$ROOTFS_OLD" = 1 ] || [ "$ROOTFS_FRESH" = 1 ] || return 0
  parked="$BK/rootfs.rolled-back"
  oldhome="$BK/rootfs.old/var/lib/milin-trial/home"
  [ ! -e "$parked" ] && [ ! -L "$parked" ] || return 1
  if [ "$ROOTFS_OLD" = 1 ]; then
    [ -d "$BK/rootfs.old" ] && [ ! -L "$BK/rootfs.old" ] || return 1
    if [ "$HOME_MOVED" = 1 ]; then
      [ -d "$HOME_DIR" ] && [ ! -L "$HOME_DIR" ] || return 1
      [ ! -e "$oldhome" ] && [ ! -L "$oldhome" ] || return 1
    fi
  fi
  return 0
}

rollback_tree() {
  [ "$ROOTFS_OLD" = 1 ] || [ "$ROOTFS_FRESH" = 1 ] || return 0
  preflight_rollback || return 1
  if [ "$ROOTFS_OLD" = 1 ] && [ "$HOME_MOVED" = 1 ]; then
    mkdir -p "$(dirname "$oldhome")" || return 1
    mv "$HOME_DIR" "$oldhome" || return 1
    [ -d "$oldhome" ] && [ ! -e "$HOME_DIR" ] || return 1
  fi
  if [ -d "$ROOTFS" ]; then
    mv "$ROOTFS" "$parked" || return 1
  fi
  if [ "$ROOTFS_OLD" = 1 ]; then
    mv "$BK/rootfs.old" "$ROOTFS" || return 1
    [ "$HOME_MOVED" != 1 ] || [ -d "$HOME_DIR" ] || return 1
  fi
  return 0
}

# Undo a partially or fully applied transaction.
rollback_transaction() {
  set +e
  preflight_rollback || return 1
  # Seed files live in the current rootfs home. Restore them before moving the
  # old home back into the old rootfs.
  if [ "$ROOTFS_OLD" = 1 ] && [ "$HOME_MOVED" = 1 ] && [ -d "$ROOTFS" ]; then
    if [ "$SEED_INSTALLED" = 1 ]; then restore_files seed "$HOME_DIR" || return 1; fi
  elif [ "$ROOTFS_FRESH" != 1 ] && [ "$ROOTFS_OLD" != 1 ]; then
    if [ "$SEED_INSTALLED" = 1 ]; then restore_files seed "$HOME_DIR" || return 1; fi
  fi

  rollback_tree || return 1

  if [ "$CONTROL_INSTALLED" = 1 ]; then restore_control || return 1; fi
  if [ "$ANDROID_INSTALLED" = 1 ]; then restore_files android "$R" || return 1; fi
  restore_state
}

on_exit() {
  rc=$?
  if [ "${APPLYING:-0}" = 1 ] && [ "$rc" -ne 0 ]; then
    set +e
    echo "APPLY_FAILED rc=$rc backup=$BKID; rolling back"
    if ! rollback_transaction; then
      echo "ROLLBACK_FAILED backup=$BKID; stopped to preserve data, inspect $BK and $ROOTFS" >&2
      cleanup_stage
      exit 1
    fi
    if [ -f "$BACKUP_ROOT/latest" ] && [ "$(cat "$BACKUP_ROOT/latest" 2>/dev/null)" = "$BKID" ]; then
      rm -f "$BACKUP_ROOT/latest"
    fi
    echo "ROLLBACK_DONE backup=$BKID"
  fi
  cleanup_stage
}

failpoint() {
  if [ -n "${FAIL_AT:-}" ] && [ "$FAIL_AT" = "$1" ]; then die "injected failure at $1"; fi
  return 0
}

check_host_gpu() {
  for src in /system /system_ext /vendor /apex /linkerconfig /system/lib64; do
    [ -d "$src" ] && [ -r "$src" ] || die "Android GPU host path unavailable: $src"
  done
  for file in /vendor/lib64/egl/libGLES_mali.so /vendor/lib64/hw/vulkan.mali.so /apex/com.android.runtime/bin/linker64; do
    [ -s "$file" ] && [ -r "$file" ] || die "Android GPU host file unavailable: $file"
  done
  [ -c /dev/mali0 ] || die "Android Mali device unavailable: /dev/mali0"
  say "HOST_GPU_PREFLIGHT_OK"
}

prepare_host_mountpoints() {
  target="$1"
  for path in system system_ext vendor apex linkerconfig root/bionic root/stub-linker-dir home dev proc sys run tmp mnt media boot srv; do
    dest="$target/$path"
    [ ! -L "$dest" ] || die "unexpected GPU mountpoint link in payload: $path"
    if [ -d "$dest" ]; then
      [ -z "$(ls -A "$dest")" ] || die "Android files embedded in rootfs: $path"
    elif [ -e "$dest" ]; then
      die "unexpected GPU mountpoint file in payload: $path"
    fi
    mkdir -p "$dest" || die "cannot create system mountpoint: $path"
    if [ "$path" = tmp ]; then chmod 1777 "$dest" || die "cannot set tmp permissions"; fi
  done
}

# Feed only a trusted rootfs component into this internal transport. A network
# client must verify authenticated chunks before forwarding them to privileged tar.
extract_rootfs_stream() {
  fifo="$STAGE/rootfs.sha.pipe"
  mkfifo "$fifo" || die "cannot create rootfs hash pipe"
  sha256sum < "$fifo" > "$STAGE/rootfs.stream.sha" &
  hasher=$!
  # Drain after tar reports end-of-archive so the hash covers gzip trailers too.
  ( set -o pipefail; tee "$fifo" | (
    tar xzf - -C "$STAGE/rootfs.new" || exit $?
    cat >/dev/null
  ) )
  unpack_rc=$?
  wait "$hasher"
  hash_rc=$?
  rm -f "$fifo"
  [ "$unpack_rc" = 0 ] && [ "$hash_rc" = 0 ] || die "rootfs stream unpack failed"
  got="$(cut -d' ' -f1 "$STAGE/rootfs.stream.sha")"
  [ "$got" = "$STREAM_SHA" ] || die "rootfs stream checksum mismatch"
  say "ROOTFS_STREAM_VERIFIED"
}

check_stream_space() {
  # Installer staging and target must support an atomic rename.
  [ "$(stat -c %d "$STAGE")" = "$(stat -c %d "$(dirname "$ROOTFS")")" ] ||
    die "rootfs staging is on a different filesystem"
  blocks="$(stat -f -c %a "$STAGE")" || die "cannot read free space"
  block_size="$(stat -f -c %S "$STAGE")" || die "cannot read block size"
  free="$(awk -v b="$blocks" -v s="$block_size" 'BEGIN {printf "%.0f", b*s}')" || die "cannot compute free space"
  say "STREAM_SPACE free=$free required=$STREAM_PEAK_BYTES"
  awk -v free="$free" -v need="$STREAM_PEAK_BYTES" 'BEGIN {exit !(free >= need)}' ||
    die "insufficient free space for streamed install"
}

cmd_apply_stream() {
  [ "$#" -eq 6 ] || die "apply-stream requires root, small bundle, release, rootfs SHA-256, peak bytes and stage parent"
  STREAM_SHA="$4"
  STREAM_PEAK_BYTES="$5"
  case "$STREAM_SHA" in *[!0123456789abcdef]*|'') die "bad rootfs SHA-256" ;; esac
  [ "${#STREAM_SHA}" = 64 ] || die "bad SHA-256 length"
  case "$STREAM_PEAK_BYTES" in *[!0-9]*|0*|'') die "bad peak byte count" ;; esac
  [ "${#STREAM_PEAK_BYTES}" -le 13 ] || die "bad peak byte count"
  [ -d "$6" ] || die "stream stage parent missing"
  STAGE=""
  consumer_preflight "$1"
  stage="$(mktemp -d "$6/milinos-stream.XXXXXX")" || die "cannot allocate stream stage"
  cmd_apply "$1" "$2" "$3" "" "$stage"
}

# ---- apply ----------------------------------------------------------------
# apply <root> <payload-archive.tar.gz> <release> [fail-at] [stage-dir]
cmd_apply() {
  init_paths "$1"
  STAGE=""
  if [ -z "${STREAM_SHA:-}" ]; then consumer_preflight "$1"; fi
  ARCHIVE="$2"
  RELEASE="$3"
  FAIL_AT="${4:-}"
  STAGE="${5:-/data/local/tmp/milinos-full-stage-$$}"
  [ -f "$ARCHIVE" ] || die "payload archive not found: $ARCHIVE"
  [ -n "$RELEASE" ] || die "release is required"
  if [ -z "$R" ]; then
    model="$(getprop ro.product.model 2>/dev/null || true)"
    [ "$model" = "M367FC" ] || [ -z "$model" ] || die "unsupported device: $model"
    check_host_gpu
    if pgrep -u 70001 -x kwin_wayland >/dev/null 2>&1 ||
       pgrep -u 70001 -x plasmashell >/dev/null 2>&1; then
      die "ordinary-user desktop is running; stop it before installing"
    fi
    if pgrep -u 70001 -x milin-space-native >/dev/null 2>&1 ||
       pgrep -f 'base/boot serve' >/dev/null 2>&1 ||
       pgrep -f 'space-base/milinbase.py' >/dev/null 2>&1; then
      die "JahuaSpace/MilinBase is running; close it before installing"
    fi
  fi

  mkdir -p "$STAGE/payload" "$STAGE/rootfs.new" "$STAGE/seed" "$STAGE/control" "$STAGE/android" || die "cannot create stage"
  tar xzf "$ARCHIVE" -C "$STAGE/payload" || die "cannot unpack payload archive"
  [ -f "$STAGE/payload/manifest.sha256" ] || die "payload/manifest.sha256 missing"
  ( cd "$STAGE/payload" && sha256sum -c manifest.sha256 >/dev/null 2>&1 ) || die "payload component checksum mismatch"

  have_rootfs=0; [ -f "$STAGE/payload/rootfs.tar.gz" ] && have_rootfs=1
  have_seed=0; [ -f "$STAGE/payload/seed.tar.gz" ] && have_seed=1
  have_control=0; [ -f "$STAGE/payload/control.tar.gz" ] && have_control=1
  have_android=0; [ -f "$STAGE/payload/android.tar.gz" ] && have_android=1
  if [ -n "${STREAM_SHA:-}" ]; then
    [ "$have_rootfs" = 0 ] || die "stream support bundle must omit rootfs.tar.gz"
    mkdir -p "$(dirname "$ROOTFS")" || die "cannot prepare rootfs parent"
    check_stream_space
    ROOTFS_SHA="$STREAM_SHA"
  else
    [ "$have_rootfs" = 1 ] || die "rootfs.tar.gz missing"
    ROOTFS_SHA="$(component_hash "$STAGE/payload/rootfs.tar.gz")"
  fi
  SEED_SHA=""; CONTROL_SHA=""; ANDROID_SHA=""
  [ "$have_seed" = 1 ] && SEED_SHA="$(component_hash "$STAGE/payload/seed.tar.gz")"
  [ "$have_control" = 1 ] && CONTROL_SHA="$(component_hash "$STAGE/payload/control.tar.gz")"
  [ "$have_android" = 1 ] && ANDROID_SHA="$(component_hash "$STAGE/payload/android.tar.gz")"

  if [ -z "$R" ]; then
    [ "$have_android" = 1 ] || die "CONSUMER_CHECK_FAILED 缺少 Android 组件。"
    tar xzf "$STAGE/payload/android.tar.gz" -C "$STAGE/android" || die "extract android failed"
    consumer_permit "$STAGE/android/data/local/tmp/milinos-apks/com.anland.consumer.apk"
    [ "$consumer_seen" = "$CONSUMER_EXPECTED" ] || die "CONSUMER_CONFLICT 载荷与已核验版本不同。"
    consumer_preflight /
  fi
  NEED_ROOTFS=1; marker_matches "$ROOTFS_MARK" "$ROOTFS_SHA" && NEED_ROOTFS=0
  NEED_SEED=0; [ "$have_seed" = 1 ] && { NEED_SEED=1; marker_matches "$SEED_MARK" "$SEED_SHA" && NEED_SEED=0; }
  NEED_CONTROL=0; [ "$have_control" = 1 ] && { NEED_CONTROL=1; marker_matches "$CONTROL_MARK" "$CONTROL_SHA" && NEED_CONTROL=0; }
  NEED_ANDROID=0; [ "$have_android" = 1 ] && { NEED_ANDROID=1; marker_matches "$ANDROID_MARK" "$ANDROID_SHA" && NEED_ANDROID=0; }

  if [ -z "$R" ] && { [ "$consumer_present" = 0 ] || [ "$consumer_seen" != "$CONSUMER_EXPECTED" ]; }; then NEED_ANDROID=1; fi
  if [ -n "${STREAM_SHA:-}" ]; then
    if [ "$NEED_ROOTFS" = 1 ]; then
      extract_rootfs_stream
      [ -f "$STAGE/rootfs.new/etc/passwd" ] || die "rootfs layout missing etc/passwd"
      prepare_host_mountpoints "$STAGE/rootfs.new"
    else
      sha256sum > "$STAGE/rootfs.stream.sha" || die "cannot hash repeated stream"
      [ "$(cut -d' ' -f1 "$STAGE/rootfs.stream.sha")" = "$STREAM_SHA" ] ||
        die "repeated rootfs stream checksum mismatch"
    fi
  fi

  mkdir -p "$BACKUP_ROOT" "$(dirname "$ROOTFS")" || die "cannot prepare targets"
  make_backup
  say "BACKUP_ID=$BKID"
  say "NEED_ROOTFS=$NEED_ROOTFS NEED_SEED=$NEED_SEED NEED_CONTROL=$NEED_CONTROL NEED_ANDROID=$NEED_ANDROID"
  APPLYING=1
  trap on_exit EXIT
  failpoint after-backup

  # ---- rootfs replacement, preserving the user's home ---------------------
  if [ "$NEED_ROOTFS" = 1 ]; then
    if [ -z "${STREAM_SHA:-}" ]; then
      tar xzf "$STAGE/payload/rootfs.tar.gz" -C "$STAGE/rootfs.new" || die "extract rootfs failed"
      [ -f "$STAGE/rootfs.new/etc/passwd" ] || die "rootfs layout missing etc/passwd"
      prepare_host_mountpoints "$STAGE/rootfs.new"
    fi
    if [ -d "$ROOTFS" ] && [ -n "$(ls -A "$ROOTFS" 2>/dev/null)" ]; then
      mv "$ROOTFS" "$BK/rootfs.old" || die "move old rootfs failed"
      ROOTFS_OLD=1
      : > "$BK/flags/rootfs.old"
    fi
    mv "$STAGE/rootfs.new" "$ROOTFS" || die "move new rootfs failed"
    if [ "$ROOTFS_OLD" = 1 ]; then
      if [ -d "$BK/rootfs.old/var/lib/milin-trial/home" ]; then
        rm -rf "$HOME_DIR"
        mkdir -p "$(dirname "$HOME_DIR")"
        mv "$BK/rootfs.old/var/lib/milin-trial/home" "$HOME_DIR" || die "move user home failed"
        HOME_MOVED=1
        : > "$BK/flags/home.moved"
      fi
    else
      ROOTFS_FRESH=1
      : > "$BK/flags/rootfs.fresh"
    fi
    write_marker "$ROOTFS_MARK" "$ROOTFS_SHA" || die "write rootfs marker failed"
  fi
  mkdir -p "$HOME_DIR" || die "create user home failed"
  chown 70001:70001 "$HOME_DIR" 2>/dev/null || true
  failpoint after-rootfs

  # ---- product runtime seed (never user data) -----------------------------
  if [ "$NEED_SEED" = 1 ]; then
    tar xzf "$STAGE/payload/seed.tar.gz" -C "$STAGE/seed" || die "extract seed failed"
    backup_files seed "$STAGE/seed" "$HOME_DIR"
    SEED_INSTALLED=1
    install_files seed "$STAGE/seed" "$HOME_DIR" "70001:70001" 1
  fi
  failpoint after-seed

  if [ "$NEED_CONTROL" = 1 ]; then
    tar xzf "$STAGE/payload/control.tar.gz" -C "$STAGE/control" || die "extract control failed"
    backup_control
    CONTROL_INSTALLED=1
    install_control
  fi
  failpoint after-control

  if [ "$NEED_ANDROID" = 1 ]; then
    [ -z "$R" ] || tar xzf "$STAGE/payload/android.tar.gz" -C "$STAGE/android" || die "extract android failed"
    backup_files android "$STAGE/android" "$R"
    ANDROID_INSTALLED=1
    install_files android "$STAGE/android" "$R" "0:0"
    install_consumer_apk
  fi
  failpoint after-android

  # ---- state markers -------------------------------------------------------
  mkdir -p "$STATE"
  write_marker "$STATE/rootfs.env" "$ROOTFS_SHA"
  [ "$have_seed" = 1 ] && write_marker "$SEED_MARK" "$SEED_SHA"
  [ "$have_control" = 1 ] && write_marker "$CONTROL_MARK" "$CONTROL_SHA"
  [ "$have_android" = 1 ] && write_marker "$ANDROID_MARK" "$ANDROID_SHA"
  printf '%s\n' "$RELEASE" > "$STATE/installed.env"
  echo "$BKID" > "$BACKUP_ROOT/latest"
  failpoint after-state

  cmd_verify "$R" "$ARCHIVE" "$RELEASE" || die "post-install verification failed"
  APPLYING=0
  say "APPLY_OK release=$RELEASE"
}

# ---- verify ----------------------------------------------------------------
# verify <root> <payload-archive.tar.gz> <release>
cmd_verify() {
  init_paths "$1"
  ARCHIVE="$2"
  RELEASE="$3"
  rc=0
  chk() { if [ "$2" = 1 ]; then echo "OK $1"; else echo "FAIL $1"; rc=1; fi; }
  STAGE="${STAGE:-/data/local/tmp/milinos-full-verify-$$}"
  mkdir -p "$STAGE/payload" 2>/dev/null
  if [ -z "${STREAM_SHA:-}" ] && [ -f "$ARCHIVE" ]; then
    tar xzf "$ARCHIVE" -C "$STAGE/payload" >/dev/null 2>&1 || true
  fi
  RFSHA="${STREAM_SHA:-}"
  [ -f "$STAGE/payload/rootfs.tar.gz" ] && RFSHA="$(component_hash "$STAGE/payload/rootfs.tar.gz")"
  [ -n "$RFSHA" ] && marker_matches "$ROOTFS_MARK" "$RFSHA"; chk rootfs_marker $(( $? == 0 ))
  [ -f "$STATE/installed.env" ] && [ "$(cat "$STATE/installed.env" 2>/dev/null)" = "$RELEASE" ]; chk installed_release $(( $? == 0 ))
  if [ -f "$STAGE/payload/seed.tar.gz" ]; then
    marker_matches "$SEED_MARK" "$(component_hash "$STAGE/payload/seed.tar.gz")"; chk seed_marker $(( $? == 0 ))
  fi
  if [ -f "$STAGE/payload/control.tar.gz" ]; then
    marker_matches "$CONTROL_MARK" "$(component_hash "$STAGE/payload/control.tar.gz")"; chk control_marker $(( $? == 0 ))
  fi
  if [ -f "$STAGE/payload/android.tar.gz" ]; then
    marker_matches "$ANDROID_MARK" "$(component_hash "$STAGE/payload/android.tar.gz")"; chk android_marker $(( $? == 0 ))
  fi
  [ -d "$HOME_DIR" ]; chk user_home $(( $? == 0 ))
  cleanup_stage
  return $rc
}

# ---- rollback --------------------------------------------------------------
# rollback <root> <backup-id>
cmd_rollback() {
  init_paths "$1"
  BKID="$2"
  case "$BKID" in ''|*[!0-9-]*) die "invalid backup id" ;; esac
  BK="$BACKUP_ROOT/$BKID"
  [ -d "$BK" ] && [ -f "$BK/id" ] && [ "$(cat "$BK/id")" = "$BKID" ] || die "backup not found: $BK"
  [ "$(cat "$BACKUP_ROOT/latest" 2>/dev/null)" = "$BKID" ] || die "only the latest backup can be rolled back"
  ROOTFS_FRESH=0; ROOTFS_OLD=0; HOME_MOVED=0
  [ -f "$BK/flags/rootfs.fresh" ] && ROOTFS_FRESH=1
  [ -f "$BK/flags/rootfs.old" ] && ROOTFS_OLD=1
  [ -f "$BK/flags/home.moved" ] && HOME_MOVED=1

  preflight_rollback || die "unsafe or already used rollback: $BK"
  if [ "$ROOTFS_FRESH" != 1 ] && [ -f "$BK/seed.list" ] && [ -d "$HOME_DIR" ]; then
    restore_files seed "$HOME_DIR" || die "cannot restore seed, preserving both trees"
  fi
  rollback_tree || die "rollback stopped to preserve data, inspect $BK and $ROOTFS"

  restore_control || die "control rollback failed; preserve backups"
  if [ -f "$BK/android.list" ]; then restore_files android "$R" || return 1; fi
  restore_state || die "state rollback failed; preserve backups"
  if [ -f "$BACKUP_ROOT/latest" ] && [ "$(cat "$BACKUP_ROOT/latest")" = "$BKID" ]; then
    rm -f "$BACKUP_ROOT/latest"
  fi
  say "ROLLBACK_OK backup=$BKID"
}

case "${1:-}" in
  gpu-preflight) check_host_gpu ;;
  apply) shift; cmd_apply "$@" ;;
  apply-stream) shift; cmd_apply_stream "$@" ;;
  verify) shift; cmd_verify "$@" ;;
  rollback) shift; cmd_rollback "$@" ;;
  *) die "usage: milinos-install.sh apply <root> <payload.tar.gz> <release> [fail-at] [stage] | verify <root> <payload.tar.gz> <release> | rollback <root> <backup-id>" ;;
esac
