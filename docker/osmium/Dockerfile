# osmium, used by the enrich-osm job to filter OpenStreetMap extracts (ADR 0005).
# Build it with: docker compose build osmium
# Both versions are pinned, because another osmium may draw outlines differently.
FROM debian:trixie-slim@sha256:faa19aad47c2bab02ff384beff2e98af8a452d6a089015a639b502e123d48979
RUN apt-get update \
    && apt-get install -y --no-install-recommends osmium-tool=1.18.0-1 \
    && rm -rf /var/lib/apt/lists/*
COPY filter-extract.sh /usr/local/bin/filter-extract
RUN chmod +x /usr/local/bin/filter-extract
