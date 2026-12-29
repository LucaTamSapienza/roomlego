output "api_url" {
  value = local.api_url
}

output "vision_url" {
  value = google_cloud_run_v2_service.roomlego["vision"].uri
}

output "edge_service_account" {
  value = google_service_account.runtime["edge"].email
}

output "repository" {
  value = "${var.region}-docker.pkg.dev/${var.project_id}/${google_artifact_registry_repository.images.repository_id}"
}
