#!/bin/sh
set -eu
cd "$(dirname "$0")"
mkdir -p .build
javac -d .build src/AlbumServer.java
exec java -cp .build AlbumServer

