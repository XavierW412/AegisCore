#!/system/bin/sh
# KSU 模块页「执行」按钮：即时开关，不用重启
# 开/关状态记在 /data/adb/aegiscore-native/off 这个文件上
DIR=/data/adb/aegiscore-native
mkdir -p "$DIR"
if [ -f "$DIR/off" ]; then
  rm -f "$DIR/off"
  echo "AegisCore Native：已开启（下次模块加载时生效）"
else
  : > "$DIR/off"
  echo "AegisCore Native：已关闭（模块不再做任何事，直到你再次执行）"
fi
