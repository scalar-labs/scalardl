# Scalar managed base image:
# - https://github.com/orgs/scalar-labs/packages/container/package/jre21
# You can confirm the digest with:
#   docker buildx imagetools inspect ghcr.io/scalar-labs/jre21:<TAG>
FROM ghcr.io/scalar-labs/jre21:21.0.13.1_2.202612240528@sha256:80f450c8ba680090008d6b5c7540d1ff264887da84a82588b955ebf859255c04

RUN groupadd -r --gid 201 scalar \
 && useradd -r --uid 201 -g scalar -s /usr/sbin/nologin scalar

WORKDIR /scalar

# The path should be relative from build/docker. The Gradle task
# copyFilesToDockerBuildContextDir copies this Dockerfile and client.tar to
# build/docker before building the image.
ADD ./client.tar .

COPY client.properties \
     log4j2.properties \
     ./

USER 201:201

ENV JAVA_OPTS='-Dlog4j.configurationFile=file:/scalar/log4j2.properties'

CMD ["tail", "-f", "/dev/null"]
