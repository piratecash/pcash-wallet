FROM node:22-bookworm-slim AS branding
WORKDIR /tools
RUN npm install --ignore-scripts --no-audit --no-fund resedit@3.1.1 pe-library@2.0.3

FROM eclipse-temurin:21-jdk-noble
RUN apt-get update && DEBIAN_FRONTEND=noninteractive apt-get install -y --no-install-recommends \
    msitools wixl unzip curl python3 git binutils \
    && rm -rf /var/lib/apt/lists/*
RUN curl --fail --location --retry 3 'https://api.adoptium.net/v3/assets/latest/21/hotspot?architecture=x64&image_type=jdk&os=windows&vendor=eclipse' -o /tmp/jdk.json \
    && python3 -c 'import json; p=json.load(open("/tmp/jdk.json"))[0]["binary"]["package"]; open("/tmp/jdk.url","w").write(p["link"]); open("/tmp/jdk.sha","w").write(p["checksum"]+"  /tmp/jdk.zip\n")' \
    && curl --fail --location --retry 3 "$(cat /tmp/jdk.url)" -o /tmp/jdk.zip \
    && sha256sum -c /tmp/jdk.sha && unzip -q /tmp/jdk.zip -d /opt/windist \
    && ln -s /opt/windist/jdk-* /opt/winjdk && rm /tmp/jdk.zip
COPY --from=branding /usr/local/bin/node /usr/local/bin/node
COPY --from=branding /tools/node_modules /tools/node_modules
COPY stage.sh windows.init.gradle package.py brand.mjs /tools/
ENTRYPOINT ["bash", "/tools/stage.sh"]
