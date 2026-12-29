variable "project_id" {
  type        = string
  description = "ID del progetto GCP con fatturazione attiva."
}

variable "region" {
  type    = string
  default = "europe-west8"
}

variable "edge_operator_email" {
  type        = string
  default     = null
  description = "Email dell'operatore autorizzato a richiedere ID token per il solo service account Edge."
  validation {
    condition = var.edge_operator_email == null || can(regex(
      "^[A-Za-z0-9_%+-]+(\\.[A-Za-z0-9_%+-]+)*@([A-Za-z0-9]([A-Za-z0-9-]*[A-Za-z0-9])?\\.)+[A-Za-z]{2,}$",
      var.edge_operator_email
    ))
    error_message = "Inserisci un indirizzo email utente valido oppure lascia edge_operator_email a null."
  }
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
