#!/usr/bin/env bash
# Valida o HAL proprietário (C) sem NDK/SDK: usa os shims de ABI em tools/abi-refs.
# Uso: tools/check-hal-syntax.sh
set -euo pipefail
root="$(cd "$(dirname "$0")/.." && pwd)"
cc="${CC:-gcc}"
flags=(
  -std=gnu11 -fsyntax-only -Wall -Wextra -Wno-unused-parameter
  -I"$root/tools/abi-refs/shim"
  -I"$root/app/src/main/cpp"
)
for src in "$root"/app/src/main/cpp/*.c; do
  echo "== $src"
  "$cc" "${flags[@]}" "$src"
done
echo "HAL C: sintaxe OK"
