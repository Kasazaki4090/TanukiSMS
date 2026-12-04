#!/system/bin/sh
if command -v magiskpolicy >/dev/null 2>&1; then
  magiskpolicy --live "allow radio zygote unix_stream_socket { read write getattr getopt setopt shutdown connectto }"
  magiskpolicy --live "allow radio zygote fd use"
elif command -v ksud >/dev/null 2>&1; then
  ksud sepolicy patch "allow radio zygote unix_stream_socket { read write getattr getopt setopt shutdown connectto }"
  ksud sepolicy patch "allow radio zygote fd use"
fi
