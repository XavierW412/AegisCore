#!/system/bin/sh
# 开机后把探测结果拷到手机存储（system_server 自己写不了 /sdcard）
# 三次机会：45s / 90s / 150s，取到就退出
DST=/sdcard/Download/DSH-Go
SRC=/data/adb/aegiscore-native/probe.txt
mkdir -p "$DST"
i=0
while [ $i -lt 3 ]; do
  if [ -s "$SRC" ]; then
    cp -f "$SRC" "$DST/aegiscore_probe.txt"
    chmod 644 "$DST/aegiscore_probe.txt"
    exit 0
  fi
  sleep 45
  i=$((i+1))
done
