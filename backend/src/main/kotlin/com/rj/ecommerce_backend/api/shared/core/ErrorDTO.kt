package com.rj.ecommerce_backend.api.shared.core

import com.fasterxml.jackson.annotation.JsonFormat
import java.time.LocalDateTime

data class ErrorDTO(
    val status: Int,
    val message: String?,
    @field:JsonFormat(shape = JsonFormat.Shape.STRING, pattern = "yyyy-MM-dd'T'HH:mm:ss")
    val timestamp: LocalDateTime?
)
