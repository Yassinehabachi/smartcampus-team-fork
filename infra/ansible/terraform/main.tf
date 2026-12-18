
terraform {
  required_providers {
    docker = {
      source  = "kreuzwerker/docker"
      version = "~> 4.2.0"
    }
  }
}

provider "docker" {}

locals {
  noeuds = {
    web1 = {
      ssh  = 2221
      http = 8081
    }
    web2 = {
      ssh  = 2222
      http = 8084
    }
  }
}

resource "docker_image" "noeud" {
  name = "smartcampus-noeud:1.0"

  build {
    context = "${path.module}/noeud"
  }

  triggers = {
    dockerfile   = filesha1("${path.module}/noeud/Dockerfile")
    cle_publique = filesha1("${path.module}/noeud/cle.pub")
  }
}

resource "docker_container" "web" {
  for_each = local.noeuds

  name     = each.key
  hostname = each.key
  image    = docker_image.noeud.image_id

  ports {
    internal = 22
    external = each.value.ssh
  }

  ports {
    internal = 80
    external = each.value.http
  }
}
