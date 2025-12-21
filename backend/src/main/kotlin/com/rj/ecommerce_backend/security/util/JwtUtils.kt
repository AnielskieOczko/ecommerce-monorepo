package com.rj.ecommerce_backend.security.util

import com.rj.ecommerce_backend.security.config.JwtConfig
import com.rj.ecommerce_backend.security.service.UserDetailsImpl
import io.jsonwebtoken.Claims
import io.jsonwebtoken.ExpiredJwtException
import io.jsonwebtoken.Jwts
import io.jsonwebtoken.MalformedJwtException
import io.jsonwebtoken.UnsupportedJwtException
import io.jsonwebtoken.io.Decoders
import io.jsonwebtoken.security.Keys
import io.jsonwebtoken.security.SecurityException
import jakarta.servlet.http.HttpServletRequest
import io.github.oshai.kotlinlogging.KotlinLogging
import io.jsonwebtoken.Jwts.claims
import org.springframework.security.core.Authentication
import org.springframework.security.core.GrantedAuthority
import org.springframework.stereotype.Component
import org.springframework.util.StringUtils
import java.util.Date
import javax.crypto.SecretKey

private val logger = KotlinLogging.logger {}

@Component
class JwtUtils(
    private val jwtConfig: JwtConfig
) {

    private val jwtSecret: String get() = jwtConfig.secret
    private val jwtTokenExpirationMs: Int get() = jwtConfig.expirationMs
    private val signingKey: SecretKey by lazy {
        Keys.hmacShaKeyFor(Decoders.BASE64.decode(jwtSecret))
    }

    fun generateJwtToken(authentication: Authentication): String {
        val userPrincipal = authentication.principal as? UserDetailsImpl
            ?: throw IllegalArgumentException("Authentication principal is not an instance of UserDetailsImpl")

        logger.info { "Generating JWT for user ID: ${userPrincipal.id}, email: ${userPrincipal.username}" }
        logger.debug { "Using JWT Expiration (from config): $jwtTokenExpirationMs ms" }

        val authorities = userPrincipal.authorities
            .map(GrantedAuthority::getAuthority)

        val now = Date()
        val expiryDate = Date(now.time + jwtTokenExpirationMs)

        return Jwts.builder()
            .subject(userPrincipal.id.toString())
            .claim("username", userPrincipal.username)
            .claim("authorities", authorities)
            .issuer("ecommerce-rj")
            .issuedAt(now)
            .expiration(expiryDate)
            .signWith(signingKey)
            .compact()
    }

    fun getTokenClaims(token: String): Claims {
        return Jwts.parser()
            .verifyWith(signingKey)
            .build()
            .parseSignedClaims(token)
            .payload
    }

    fun getUsernameFromJwtToken(token: String): String? {
        return try {
            getTokenClaims(token).get("username", String::class.java)
        } catch (e: Exception) {
            logger.warn(e) { "Could not get username from JWT: Token might be invalid or claim missing." }
            null
        }
    }

    fun getUserIdFromJwtToken(token: String): Long? {
        return try {
            getTokenClaims(token).subject?.toLongOrNull()
        } catch (e: Exception) {
            logger.warn(e) { "Could not get user ID from JWT: Token might be invalid." }
            null
        }
    }

    fun parseJwt(request: HttpServletRequest): String? {
        val headerAuth = request.getHeader("Authorization")
        if (StringUtils.hasText(headerAuth) && headerAuth.startsWith("Bearer ", ignoreCase = true)) {
            return headerAuth.substring(7)
        }
        return null
    }

    fun validateJwtToken(authToken: String?): Boolean {

        if (authToken.isNullOrBlank()) {
            logger.debug { "JWT validation failed: Token was null or blank." }
            return false
        }

        try {
            val claims = Jwts.parser()
                .verifyWith(signingKey)
                .build()
                .parseSignedClaims(authToken)

            val payload = claims.payload

            // 1. Check if the expiration claim actually exists
            if (claims.payload.expiration == null) {
                logger.warn { "JWT validation failed: Missing expiration claim." }
                return false
            }

            // 2. Check if the issued at claim actually exists
            if (payload.issuedAt == null) {
                logger.warn { "JWT validation failed: Missing issuedAt claim." }
                return false
            }

            // 2. You can also enforce the issuer here
            if (claims.payload.issuer != "ecommerce-rj") {
                logger.warn { "JWT validation failed: Invalid issuer." }
                return false
            }

            // 3. Check username
            // use safe cast (if username is a string it will cast it to string,
            // if it is anything else it will return null instead of crashing app
            val userName = payload["username"] as? String
            if(userName.isNullOrBlank()) {
                logger.warn { "JWT validation failed: Invalid username." }
                return false
            }

            //4. Check authorities
            // Safe casting plus star List<*> - it means: I expect it to be a List, but I am not sure what would be a type
            val authorities = payload["authorities"] as? List<*>
            if (authorities.isNullOrEmpty()) {
                logger.warn { "JWT validation failed: Missing or empty authorities claim." }
                return false
            }

            // 5. Check subject claim
            val subject = payload.subject
            if (subject == null) {
                logger.warn { "JWT validation failed: Missing subject claim." }
                return false
            }

            // 6. Check if subject contains user id
            val userId = subject.toLongOrNull()
            if (userId == null) {
                if (subject.isBlank()) {
                    logger.warn { "JWT validation failed: Subject claim is empty or blank." }
                } else {
                    logger.warn { "JWT validation failed: Subject '$subject' is not a valid numeric ID." }
                }
                return false
            }



            return true
        } catch (e: SecurityException) {
            logger.warn { "Invalid JWT signature: ${e.message}" }
        } catch (e: MalformedJwtException) {
            logger.warn { "Invalid JWT token: ${e.message}" }
        } catch (e: ExpiredJwtException) {
            logger.warn { "JWT token is expired: ${e.message}" }
        } catch (e: UnsupportedJwtException) {
            logger.warn { "JWT token is unsupported: ${e.message}" }
        } catch (e: IllegalArgumentException) {
            logger.warn { "JWT claims string is empty or argument is invalid: ${e.message}" }
        } catch (e: Exception) {
            logger.error(e) { "Unexpected error validating JWT token."}
        }
        return false
    }
}