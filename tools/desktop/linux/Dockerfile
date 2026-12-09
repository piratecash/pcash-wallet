FROM eclipse-temurin:21-jdk-noble
RUN apt-get update && DEBIAN_FRONTEND=noninteractive apt-get install -y --no-install-recommends \
    git fakeroot dpkg-dev binutils file libasound2t64 libcups2t64 \
    libfontconfig1 libfreetype6 libx11-6 libxext6 libxi6 libxrender1 libxtst6 \
    && rm -rf /var/lib/apt/lists/*
COPY package.sh /tools/package.sh
ENTRYPOINT ["bash", "/tools/package.sh"]
