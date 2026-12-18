# World server (MODERNIZATION.md Phase 2/3): the live world + the built web
# client, one image.
#   docker build -t bluproto .
#   docker run -p 7070:7070 -e SEED=42 -e COMMAND_TOKEN=secret bluproto

# 1 · Build the Vite/TS client -> client/dist.
FROM node:22-slim AS client
WORKDIR /client
COPY client/package.json client/package-lock.json* ./
RUN npm install --no-audit --no-fund
COPY client/ ./
RUN npm run build

# 2 · Build the server, folding the prebuilt client into its static resources.
FROM gradle:8.14-jdk21 AS build
WORKDIR /build
# Dependency layer first: copy only the build scripts and resolve dependencies,
# so this expensive download is a cache hit whenever only source changes (the
# layer is keyed on the build files, not the sources). Downloads land in the
# image's Gradle home, so the cached layer carries them into the build below.
COPY settings.gradle ./
COPY engine/build.gradle ./engine/
COPY server/build.gradle ./server/
RUN gradle :server:dependencies --no-daemon -q || true
# Sources, then the actual build (reuses the warm dependency cache above).
COPY . .
COPY --from=client /client/dist ./client/dist
RUN gradle :server:installDist --no-daemon -q

# 3 · Runtime.
FROM eclipse-temurin:21-jre
WORKDIR /app
COPY --from=build /build/server/build/install/server/ ./
# Sprites and ground textures load from the filesystem-relative res/ dir.
COPY res/ ./res/
# Stamp the built commit so /api/health reports exactly what's live (set by
# the publish workflow; "dev" for a plain local build).
ARG GIT_SHA=dev
# The reset this build descends from: the last commit on master carrying a
# `[reset-world]` in its subject (found by the publish workflow), or "none". The
# server keeps the saved world across a deploy unless this differs from the
# epoch the save was written under -- see WorldHost.boot.
ARG WORLD_EPOCH=none
ENV PORT=7070 SEED=7 BUILD_VERSION=$GIT_SHA WORLD_EPOCH=$WORLD_EPOCH
# Heap ceiling for the 2 GB VPS. Per-chunk layer baking (no whole-level image
# buffers) cut the bake's peak from >1 GB to under 384 MB; 768 MB leaves the
# bake its headroom and a world of a few thousand bodies its live set. If the
# heap still runs out, the JVM exits rather than sitting dead with the world
# stopped -- compose restarts it (restart: unless-stopped), from the last world
# save -- and leaves a heap dump and a GC log on the data volume, so
# the next such crash says what filled the heap instead of only that it filled.
# -Dbluproto.v2=all: every clade runs the v2 mind interface (tri-state acts,
# body reflexes, blank founders). The scenario suite runs without it.
ENV JAVA_OPTS="-Dbluproto.v2=all -Xmx768m -XX:+ExitOnOutOfMemoryError -XX:+HeapDumpOnOutOfMemoryError -XX:HeapDumpPath=/data/oom.hprof -Xlog:gc:file=/data/gc.log:time,uptime:filecount=3,filesize=5m"
EXPOSE 7070
CMD ["./bin/server"]
