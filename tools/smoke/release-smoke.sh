#!/usr/bin/env bash
# Smoke test of the release APK (minified with R8, as people install it) on an emulator:
# adds a chord sheet by hand, by pasting and by sharing text, and fails on any crash.
set -euo pipefail
APK=${1:-Cantorial.apk}
PKG=com.raulhrn.vox
HERE=$(cd "$(dirname "$0")" && pwd)
tap() { python3 "$HERE/tap.py" "$1"; }
type_text() { adb shell "input text '$1'"; sleep 0.5; }

crashed() {
  if adb logcat -d -b crash | grep -q "FATAL EXCEPTION\|AndroidRuntime"; then
    echo "::error::O app fechou: $1"
    adb logcat -d -b crash
    exit 1
  fi
  if ! adb shell pidof "$PKG" >/dev/null; then
    echo "::error::O app não está mais aberto: $1"
    adb logcat -d | tail -200
    exit 1
  fi
}

adb install -r "$APK"
adb shell pm grant "$PKG" android.permission.RECORD_AUDIO || true
adb logcat -c
adb logcat -b crash -c || true
adb shell am start -W -n "$PKG/.MainActivity"
sleep 4
crashed "ao abrir"

echo "== Escrever uma cifra"
tap "Cifras"
tap "Adicionar cifra"
crashed "ao abrir Nova cifra"
tap "Artista *"; type_text "MORADA"
tap "Letra e acordes *"; type_text "D9%s|%sG6%s|%sA4"
adb shell input keyevent KEYCODE_BACK; sleep 1
tap "Salvar"
crashed "ao salvar a cifra escrita"
adb shell input keyevent KEYCODE_BACK; sleep 1

echo "== Colar uma cifra"
tap "Importar cifras"
crashed "ao abrir Importar cifras"
tap "Colar texto"
tap "Cole aqui a cifra"; type_text "Artista:%sfhop%smusic"
adb shell input keyevent KEYCODE_ENTER; type_text "Bm%s|%sG%s|%sEm"
adb shell input keyevent KEYCODE_BACK; sleep 1
tap "Ler o texto"
crashed "ao ler o texto colado"
tap "Importar cifra"
crashed "ao importar a cifra colada"

echo "== Compartilhar uma cifra com o app"
adb shell am start -W -a android.intent.action.SEND -t text/plain -n "$PKG/.MainActivity" \
  --es android.intent.extra.SUBJECT "'Salzband - Somos Um'" \
  --es android.intent.extra.TEXT "'Tom: E

Intro 4x:
E | F#m | C#m'"
sleep 3
crashed "ao receber a cifra compartilhada"
tap "Importar cifra"
crashed "ao importar a cifra compartilhada"

echo "== Acordes: escuta e braço do violão"
adb shell input keyevent KEYCODE_BACK; sleep 1
tap "Acordes"
sleep 3
crashed "ao ouvir acordes"
tap "Calculadora"
tap "Corda 5, casa 3"
tap "Corda 4, casa 2"
tap "Corda 2, casa 1"
crashed "ao desenhar um acorde"
tap "Ouvir acorde"
sleep 2
crashed "ao tocar o acorde"

echo "Nenhum fechamento do app."
