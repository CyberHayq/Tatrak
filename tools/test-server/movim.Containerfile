# Disposable Movim v0.35.5 + PostgreSQL + Prosody, all in one container, for movim_rich_check.py.
# podman build -t tatrak-movim-probe -f tools/test-server/movim.Containerfile tools/test-server
FROM docker.io/library/debian:trixie
RUN apt-get update && DEBIAN_FRONTEND=noninteractive apt-get install -y --no-install-recommends \
    php-cli php-mbstring php-imagick php-gd php-pgsql php-xml php-zip php-curl composer unzip \
    postgresql prosody python3-slixmpp python3-websockets openssl ca-certificates curl \
    && apt-get clean && rm -rf /var/lib/apt/lists/*
RUN mkdir /movim && curl -fsSL https://codeload.github.com/movim/movim/tar.gz/refs/tags/v0.35.5 \
    | tar xz -C /movim --strip-components=1 \
    && cd /movim && COMPOSER_ALLOW_SUPERUSER=1 composer install --no-dev --no-interaction --no-progress \
    && rm -rf /root/.composer /root/.cache
COPY movim_rich_check.py /movim_rich_check.py
ENTRYPOINT ["python3", "-u", "/movim_rich_check.py"]
