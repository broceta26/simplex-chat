# syntax=docker/dockerfile:1
FROM python:3.12-slim-bookworm

RUN apt-get update && apt-get install -y --no-install-recommends \
        ffmpeg libgmp10 libnuma1 libsqlite3-0 libssl3 zlib1g \
    && rm -rf /var/lib/apt/lists/* \
    && useradd --uid 1000 --create-home shapat \
    && install -d -m 0700 -o shapat -g shapat /data

WORKDIR /opt/shapat-most
COPY packages/simplex-chat-python ./simplex-chat-python
COPY apps/shapat-most ./app
RUN pip install --no-cache-dir ./simplex-chat-python ./app

USER shapat
RUN python -m simplex_chat install

ENV PYTHONUNBUFFERED=1
ENTRYPOINT ["shapat-most"]
