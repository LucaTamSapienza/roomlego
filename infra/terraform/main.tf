terraform {
  required_version = ">= 1.6"
  required_providers {
    google-beta = {
      source  = "hashicorp/google-beta"
      version = "~> 6.50.0"
    }
  }
}

provider "google-beta" {
  project               = var.project_id
  region                = var.region
  user_project_override = true
  billing_project       = var.project_id
}

resource "google_project_service" "enabled" {
  provider = google-beta
  for_each = toset([
    "artifactregistry.googleapis.com",
    "cloudresourcemanager.googleapis.com",
    "firebase.googleapis.com",
    "firebaserules.googleapis.com",
    "firestore.googleapis.com",
    "iam.googleapis.com",
    "iamcredentials.googleapis.com",
    "identitytoolkit.googleapis.com",
    "run.googleapis.com"
  ])
  service            = each.value
  disable_on_destroy = false
}

resource "google_firebase_project" "roomlego" {
  provider   = google-beta
  project    = var.project_id
  depends_on = [google_project_service.enabled]
}

resource "google_identity_platform_config" "auth" {
  provider = google-beta
  project  = var.project_id
  multi_tenant {
    allow_tenants = false
  }
  sign_in {
    email {
      enabled           = true
      password_required = true
    }
    anonymous {
      enabled = false
    }
    phone_number {
      enabled            = false
      test_phone_numbers = {}
    }
  }
  depends_on = [google_firebase_project.roomlego]
}

resource "google_firestore_database" "default" {
  provider                = google-beta
  project                 = var.project_id
  name                    = "(default)"
  location_id             = var.region
  type                    = "FIRESTORE_NATIVE"
  delete_protection_state = "DELETE_PROTECTION_ENABLED"
  depends_on              = [google_firebase_project.roomlego]
}

resource "google_firebaserules_ruleset" "read_only" {
  provider = google-beta
  project  = var.project_id
  source {
    files {
      name    = "firestore.rules"
      content = file("${path.module}/firestore.rules")
    }
  }
  depends_on = [google_firestore_database.default]
}

resource "google_firebaserules_release" "firestore" {
  provider     = google-beta
  project      = var.project_id
  name         = "cloud.firestore"
  ruleset_name = google_firebaserules_ruleset.read_only.id
}

resource "google_artifact_registry_repository" "images" {
  provider      = google-beta
  location      = var.region
  repository_id = "roomlego"
  format        = "DOCKER"
  depends_on    = [google_project_service.enabled]
}
