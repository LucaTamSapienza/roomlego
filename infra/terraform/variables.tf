variable "project_id" {
  type        = string
  description = "ID del progetto GCP con fatturazione attiva."
}

variable "region" {
  type    = string
  default = "europe-west8"
}

variable "api_image" {
  type        = string
  description = "URI completo dell'immagine API linux/amd64."
}

variable "vision_image" {
  type        = string
  description = "URI completo dell'immagine Vision linux/amd64."
}

variable "vision_backend" {
  type    = string
  default = "opencv"
  validation {
    condition     = contains(["opencv", "yolo"], var.vision_backend)
    error_message = "Usa opencv o yolo, come nell'argomento di build VISION_BACKEND."
  }
}
