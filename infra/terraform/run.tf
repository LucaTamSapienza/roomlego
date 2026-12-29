data "google_project" "current" {
  provider   = google-beta
  project_id = var.project_id
}

resource "google_service_account" "runtime" {
  provider   = google-beta
  for_each   = toset(["api", "vision", "edge"])
  account_id = "roomlego-${each.key}"
  depends_on = [google_project_service.enabled]
}

resource "google_service_account_iam_member" "edge_operator" {
  provider           = google-beta
  count              = var.edge_operator_email == null ? 0 : 1
  service_account_id = google_service_account.runtime["edge"].name
  role               = "roles/iam.serviceAccountOpenIdTokenCreator"
  member             = "user:${var.edge_operator_email}"
}

resource "google_project_iam_member" "database" {
  provider = google-beta
  for_each = {
    api    = "roles/datastore.user"
    vision = "roles/datastore.viewer"
  }
  project = var.project_id
  role    = each.value
  member  = "serviceAccount:${google_service_account.runtime[each.key].email}"
}

locals {
  api_url = "https://roomlego-api-${data.google_project.current.number}.${var.region}.run.app"
  services = {
    api = {
      image       = var.api_image
      cpu         = "1"
      memory      = "512Mi"
      concurrency = 20
      port        = 8080
      timeout     = "30s"
      env = {
        EDGE_SERVICE_ACCOUNT    = google_service_account.runtime["edge"].email
        EDGE_SERVICE_ACCOUNT_ID = google_service_account.runtime["edge"].unique_id
        EDGE_TOKEN_AUDIENCE     = local.api_url
        FORWARDED_ALLOW_IPS     = "*"
      }
    }
    vision = {
      image       = var.vision_image
      cpu         = "4"
      memory      = "8Gi"
      concurrency = 1
      port        = 8000
      timeout     = "120s"
      env = {
        DEPLOY_MODE         = "cloud"
        FIREBASE_PROJECT_ID = var.project_id
        ROOMLEGO_BENCHMARK  = "1"
        VISION_BACKEND      = var.vision_backend
        CLOUD_API_URL       = local.api_url
      }
    }
  }
}

resource "google_cloud_run_v2_service" "roomlego" {
  provider            = google-beta
  for_each            = local.services
  name                = "roomlego-${each.key}"
  location            = var.region
  ingress             = "INGRESS_TRAFFIC_ALL"
  deletion_protection = true
  scaling {
    manual_instance_count = 0
    min_instance_count    = 0
  }
  lifecycle {
    postcondition {
      condition     = each.key != "api" || contains(self.urls, local.api_url)
      error_message = "L'URL usato da Vision e come audience Edge deve essere pubblicato dal servizio API."
    }
  }
  template {
    service_account                  = google_service_account.runtime[each.key].email
    max_instance_request_concurrency = each.value.concurrency
    timeout                          = each.value.timeout
    scaling {
      min_instance_count = 0
      max_instance_count = 2
    }
    containers {
      image = each.value.image
      ports {
        container_port = each.value.port
      }
      resources {
        limits = {
          cpu    = each.value.cpu
          memory = each.value.memory
        }
        cpu_idle = true
      }
      env {
        name  = "GOOGLE_CLOUD_PROJECT"
        value = var.project_id
      }
      dynamic "env" {
        for_each = each.value.env
        content {
          name  = env.key
          value = env.value
        }
      }
    }
  }
  depends_on = [
    google_project_service.enabled,
    google_project_iam_member.database
  ]
}

# Firebase ID tokens are verified inside the containers.
resource "google_cloud_run_v2_service_iam_member" "invoke" {
  provider = google-beta
  for_each = google_cloud_run_v2_service.roomlego
  project  = var.project_id
  location = each.value.location
  name     = each.value.name
  role     = "roles/run.invoker"
  member   = "allUsers"
}
