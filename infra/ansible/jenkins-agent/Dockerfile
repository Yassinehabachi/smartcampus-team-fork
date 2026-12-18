
FROM jenkins/jenkins:lts-jdk21

USER root

ARG DOCKER_GID=1001

# Installer les outils système
RUN apt-get update && apt-get install -y \
    docker.io \
    curl \
    unzip \
    python3 \
    python3-venv \
    python3-pip \
    openssh-client \
    && rm -rf /var/lib/apt/lists/*

# Donner accès au groupe Docker
RUN groupmod -g ${DOCKER_GID} docker \
    && usermod -aG docker jenkins

# Installer Terraform
ARG TERRAFORM_VERSION=1.9.8

RUN curl -fsSLo /tmp/terraform.zip \
    https://releases.hashicorp.com/terraform/${TERRAFORM_VERSION}/terraform_${TERRAFORM_VERSION}_linux_amd64.zip \
    && unzip /tmp/terraform.zip -d /usr/local/bin \
    && rm /tmp/terraform.zip

# Installer Ansible et Ansible-lint dans un environnement virtuel
RUN python3 -m venv /opt/ansible \
    && /opt/ansible/bin/pip install --no-cache-dir \
       ansible-core ansible-lint

ENV PATH="/opt/ansible/bin:${PATH}"

USER jenkins
