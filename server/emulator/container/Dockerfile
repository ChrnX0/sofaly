# Android TV emulator for the nightly end-to-end test (server/emulator/README.md).
# The SDK and the system image are downloaded at run time (about 75 s inside Cloudflare), so the image stays small.
FROM ubuntu:24.04
RUN apt-get update && apt-get install -y --no-install-recommends openjdk-17-jdk-headless unzip curl ca-certificates \
    jq libpulse0 libgl1 libnss3 libxcomposite1 libxcursor1 libxdamage1 libxi6 libxtst6 libasound2t64 libxkbfile1 libbsd0 \
    && rm -rf /var/lib/apt/lists/*
COPY run.sh /run.sh
RUN chmod +x /run.sh
CMD ["/run.sh"]
