#!/bin/sh
# SPDX-License-Identifier: GPL-3.0-only
set -eu
cd "$(dirname "$0")"
xml=${FAKE_INPUT_XML:-/usr/share/plasma-wayland-protocols/fake-input.xml}
layer=${LAYER_SHELL_INCLUDE:-/usr/include}
test -r "$xml" && test -r "$layer/LayerShellQt/Window" || { echo "Missing fake-input.xml or LayerShellQt/Window" >&2; exit 1; }
pkg-config --exists Qt6Widgets Qt6DBus wayland-client
mkdir -p build
wayland-scanner client-header "$xml" build/fake.h
wayland-scanner private-code "$xml" build/fake.c
cc $(pkg-config --cflags wayland-client) -c build/fake.c -o build/fake.o
"$(pkg-config --variable=libexecdir Qt6Core)/moc" keyboard.cpp -o build/keyboard.moc
c++ -std=c++17 -O1 -Ibuild -I"$layer" keyboard.cpp build/fake.o -o build/milin-input $(pkg-config --cflags --libs Qt6Widgets Qt6DBus wayland-client) -l:libLayerShellQtInterface.so.6
