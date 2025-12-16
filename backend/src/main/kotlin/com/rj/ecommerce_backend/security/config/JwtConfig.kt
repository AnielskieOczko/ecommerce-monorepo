package com.rj.ecommerce_backend.security.config

import io.github.oshai.kotlinlogging.KotlinLogging
import io.jsonwebtoken.io.Decoders
import jakarta.annotation.PostConstruct
import jakarta.validation.Valid
import jakarta.validation.constraints.Min
import jakarta.validation.constraints.NotBlank
import org.springframework.boot.context.properties.ConfigurationProperties
import org.springframework.scheduling.annotation.EnableScheduling
import org.springframework.stereotype.Component
import org.springframework.validation.annotation.Validated

@Component
@ConfigurationProperties(prefix = "jwt")
@EnableScheduling
class JwtConfig {

    private val logger = KotlinLogging.logger {}


    @field:NotBlank(message = "JWT secret cannot be blank.")
    lateinit var secret: String


    @PostConstruct
    fun validateSecret() {
        if (secret.isBlank()) {
            logger.error { "JWT secret validation failed: secter is blank" }
        }

        try {
            val secretBytes = Decoders.BASE64.decode(secret)
            val keyLength = secretBytes.size * 8 // convert bytes to bits

            if (keyLength < 256) {
                logger.error { "JWT secret validation failed: Secret is too weak ($keyLength bits). Minimum required: 256 bits." }
                throw IllegalStateException(
                    "JWT secret must be at least 256 bits (32 bytes), current: $keyLength bits.\n" +
                            "Generate a secure secret with: openssl rand -base64 64"
                )
            }

        } catch (e: IllegalArgumentException) {
            logger.error(e) { "JWT secret validation failed: Invalid base64 encoding" }
            throw IllegalStateException("JWT secret must be valid base64 encoded. Generate with: openssl rand -base64 64", e)
        }

    }

    @field:Min(value = 900000, message = "JWT expiration (expirationMs) must be at least 15 minutes (900000 ms).")
    val expirationMs: Int = 1800000  // 30 minutes default

    @field:Valid
    var cleanup: Cleanup = Cleanup()


    @Validated
    data class Cleanup(
        @field:NotBlank(message = "Cleanup cron expression cannot be blank.")

        var cron: String = "0 0 * * * *", // Default: every hour at minute 0, second 0

        @field:Min(value = 1, message = "Cleanup batch size must be at least 1.")
        var batchSize: Int = 1000 // Default
    )
}

