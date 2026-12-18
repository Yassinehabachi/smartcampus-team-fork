
output "inventaire" {
  description = "Inventaire Ansible généré automatiquement"
  value = templatefile("${path.module}/hosts.tftpl", {
    noeuds = local.noeuds
  })
}
