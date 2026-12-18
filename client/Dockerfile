# Scalar managed base image:
# - https://github.com/orgs/scalar-labs/packages/container/package/jre21
# You can confirm the digest with:
#   docker buildx imagetools inspect ghcr.io/scalar-labs/jre21:<TAG>
FROM ghcr.io/scalar-labs/jre21:21.0.13.1_2.202612080839@sha256:1b252813381360cc8883efb4d1ed104647b1eea9639c3afbd8842570469f30af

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
