package com.rj.ecommerce_backend.security.util

import com.rj.ecommerce_backend.TestFixtures
import com.rj.ecommerce_backend.security.config.JwtConfig
import com.rj.ecommerce_backend.security.service.UserDetailsImpl
import com.rj.ecommerce_backend.user.domain.User
import io.jsonwebtoken.Jwts
import io.jsonwebtoken.io.Decoders
import io.jsonwebtoken.security.Keys
import io.mockk.clearAllMocks
import io.mockk.every
import io.mockk.mockk
import jakarta.servlet.http.HttpServletRequest
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.security.core.Authentication
import org.springframework.security.core.context.SecurityContextHolder
import java.util.Date
import javax.crypto.SecretKey

class JwtUtilsTest {
    // Properties used across multiple tests
    private lateinit var jwtUtils: JwtUtils
    private lateinit var jwtConfig: JwtConfig
    private lateinit var testFixtures: TestFixtures

    // Global "Ingredients"
    private lateinit var user: User
    private lateinit var userPrincipal: UserDetailsImpl
    private lateinit var authentication: Authentication

    // A pre-baked token (created via Jwts.builder) for testing Parsing/Validation
    private lateinit var validTokenString: String
    private lateinit var request: HttpServletRequest

    @BeforeEach
    fun setUp() {
        // 1. Infrastructure
        SecurityContextHolder.setStrategyName(SecurityContextHolder.MODE_THREADLOCAL)
        SecurityContextHolder.clearContext()
        testFixtures = TestFixtures

        // 2. Mocks & Config
        jwtConfig = mockk<JwtConfig>()
        val testSecret = "dGVzdC1zZWNyZXQta2V5LXRoYXQtaXMtYXQtbGVhc3QtMjU2LWJpdHMtbG9uZy1mb3ItdGVzdGluZwo="
        every { jwtConfig.secret } returns testSecret
        every { jwtConfig.expirationMs } returns 3600000
        jwtUtils = JwtUtils(jwtConfig)

        // 3. Initialize Global Ingredients
        user = testFixtures.createTestUser()
        userPrincipal = testFixtures.createTestUserDetailsImpl(user)

        authentication = mockk<Authentication>()
        every { authentication.principal } returns userPrincipal

        // 4. Create a "Control" Token (Manual creation)
        // This is used to test if your parser can read standard JWTs
        val secretKey = Keys.hmacShaKeyFor(Decoders.BASE64.decode(testSecret))
        validTokenString = Jwts.builder()
            .subject(user.id.toString())
            .claim("username", userPrincipal.username)
            .claim("authorities", userPrincipal.authorities.map { it.authority })
            .issuer("ecommerce-rj")
            .issuedAt(Date())
            .expiration(Date(System.currentTimeMillis() + 3600000))
            .signWith(secretKey)
            .compact()

        // 5. Setup Request
        request = mockk<HttpServletRequest>()
        every { request.getHeader("Authorization") } returns "Bearer $validTokenString"
    }

    @AfterEach
    fun tearDown() {
        SecurityContextHolder.clearContext()
        clearAllMocks()
    }


// ===============================================================
    // TOKEN GENERATION TESTS
    // ===============================================================

    @Test
    fun `generateJwtToken should create a valid token with expected claims`() {
        // Act
        val token = jwtUtils.generateJwtToken(authentication)

        // Assert
        assertNotNull(token)

        // Round-trip verification: extract data from the newly generated token
        assertEquals(userPrincipal.id.toString(), jwtUtils.getUserIdFromJwtToken(token).toString())
        assertEquals(userPrincipal.username, jwtUtils.getUsernameFromJwtToken(token))

        val claims = jwtUtils.getTokenClaims(token)
        assertEquals("ecommerce-rj", claims.issuer)

        val authorities = claims["authorities"] as? List<*>
        assertNotNull(authorities)
        assertTrue(authorities!!.contains("ROLE_USER"))

        assertTrue(jwtUtils.validateJwtToken(token))
    }

    // ===============================================================
    // REQUEST HEADER PARSING TESTS
    // ===============================================================

    @Test
    fun `parseJwt should extract token from Authorization header`() {
        // Arrange done in setup
        // Act
        val extractedToken = jwtUtils.parseJwt(request)

        // Assert
        assertNotNull(extractedToken)
        assertEquals(extractedToken, validTokenString)
    }

    @Test
    fun `parseJwt should return null for Basic authentication headers`() {
        // Arrange: Overriding the "Bearer" setup from BeforeEach
        every { request.getHeader("Authorization") } returns "Basic dXNlcjpwYXNz"

        // Act
        val result = jwtUtils.parseJwt(request)

        // Assert
        assertNull(result, "Should not extract a token if the prefix is 'Basic'")
    }

    @Test
    fun `parseJwt should return null for empty authentication headers`() {
        // Arrange: Overriding the "Bearer" setup from BeforeEach
        every { request.getHeader("Authorization") } returns ""

        // Act
        val result = jwtUtils.parseJwt(request)

        // Assert
        assertNull(result, "Should not extract a token if Authentication header is empty")
    }

    // ===============================================================
    // DATA EXTRACTION TESTS (GETTERS)
    // ===============================================================

    @Test
    fun `getUsernameFromJwtToken should return correct email from valid token`() {
        // Arrange is already done in setUp

        // Act
        val userNameFromToken = jwtUtils.getUsernameFromJwtToken(validTokenString)

        // Assert
        assertNotNull(userNameFromToken)
        assertEquals(userPrincipal.username, userNameFromToken)
    }

    @Test
    fun `getUserIdFromJwtToken should return correct ID from subject`() {
        // Arrange is already done in setUp

        // Act
        val userIdFromTokensSubject = jwtUtils.getTokenClaims(validTokenString).subject

        // Assert
        assertEquals(userPrincipal.id.toString(), userIdFromTokensSubject.toString())
    }

    @Test
    fun `getUserIdFromJwtToken should return null for non-numeric subject or invalid token`() {
        // Arrange partially done in setup
        val secretKey: SecretKey = Keys.hmacShaKeyFor(Decoders.BASE64.decode(jwtConfig.secret))

        // create manually token with invalid subject
        val invalidToken = Jwts.builder()
            .subject("abc-is-not-a-number")
            .claim("username", user.email.value)
            .expiration(Date(System.currentTimeMillis() + jwtConfig.expirationMs))
            .signWith(secretKey)
            .compact()

        // Act
        val result = jwtUtils.getUserIdFromJwtToken(invalidToken)

        // Assert
        assertNull(result, "Should return null when subject is not numeric ID")
    }

    @Test
    fun `getUsernameFromJwtToken should return null when the token signature is tampered`() {
        // 1. Arrange: done in test setup
        // 2. Tamper it: Change the last few characters of the signature
        val tamperedToken = validTokenString.substring(0, validTokenString.length - 4) + "abcd"

        // 3. Act
        val result = jwtUtils.getUsernameFromJwtToken(tamperedToken)

        // 4. Assert
        assertNull(result, "Should return null because the signature is invalid")
    }

    @Test
    fun `getUsernameFromJwtToken should return null when the token is expired`() {
        // Arrange: Create a token that expired 1 hour ago
        val secretKey = Keys.hmacShaKeyFor(Decoders.BASE64.decode(jwtConfig.secret))
        val expiredToken = Jwts.builder()
            .subject(user.id.toString())
            .issuedAt(Date(System.currentTimeMillis() - 7200000))
            .expiration(Date(System.currentTimeMillis() - jwtConfig.expirationMs)) // 1 hour ago
            .signWith(secretKey)
            .compact()

        // Act
        val result = jwtUtils.getUsernameFromJwtToken(expiredToken)

        // Assert
        assertNull(result, "Should return null because the token is expired")
    }

    @Test
    fun `getUsernameFromJwtToken should return null for malformed string`() {
        // Arrange done in setup
        // Act
        val result = jwtUtils.getUsernameFromJwtToken("not-a-jwt-token")

        // Assert
        assertNull(result)
    }

    // ===============================================================
    // TOKEN INTEGRITY & SECURITY VALIDATION TESTS
    // ===============================================================

    @Test
    fun `validateJwtToken should return true for valid token`() {
        // Arrange done in setup
        // Act
        val result = jwtUtils.validateJwtToken(validTokenString)

        // Assert
        assertTrue(result, "Should return true if token is valid")
    }

    @Test
    fun `validateJwtToken should return false for tampered token`() {
        // Arrange
        // Poison token
        val tamperedToken = validTokenString.substring(0, validTokenString.length - 4) + "abcd"

        // Act
        val result = jwtUtils.validateJwtToken(tamperedToken)

        // Assert
        assertFalse(result, "Should return false if token is not valid.")
    }

    @Test
    fun `validateJwtToken should return false for an empty string`() {
        // Arrange done in setup
        // Act
        val result = jwtUtils.validateJwtToken("")

        // Assert
        assertFalse(result)
    }

    @Test
    fun `validateJwtToken should return false for expired token`() {
        // Arrange: Create a token that expired 1 hour ago
        val secretKey = Keys.hmacShaKeyFor(Decoders.BASE64.decode(jwtConfig.secret))
        val expiredToken = Jwts.builder()
            .subject(user.id.toString())
            .claim("username", userPrincipal.username)
            .claim("authorities", userPrincipal.authorities.map { it.authority })
            .issuedAt(Date(System.currentTimeMillis() - 7200000))
            .expiration(Date(System.currentTimeMillis() - jwtConfig.expirationMs)) // 1 hour ago
            .signWith(secretKey)
            .compact()

        // Act
        val result = jwtUtils.validateJwtToken(expiredToken)

        // Assert
        assertFalse(result, "Should return false because the token is expired")
    }

    @Test
    fun `validateJwtToken should return false for unsupported (unsigned) token`() {
        // Arrange: Create a "Plain" JWT (No signature)
        val unsignedToken = Jwts.builder()
            .subject(user.id.toString())
            .claim("username", userPrincipal.username)
            .claim("authorities", userPrincipal.authorities.map { it.authority })
            .issuer("ecommerce-rj")
            .issuedAt(Date(System.currentTimeMillis()))
            .compact()

        // Act
        val result = jwtUtils.validateJwtToken(unsignedToken)

        // Assert
        assertFalse(result, "Should return false because unsigned tokens are unsupported")
    }

    // ===============================================================
    // BUSINESS POLICY & REQUIRED CLAIMS VALIDATION TESTS
    // ===============================================================

    @Test
    fun `validateJwtToken should return false when expiration claim is missing`() {
        // Arrange
        val secretKey = Keys.hmacShaKeyFor(Decoders.BASE64.decode(jwtConfig.secret))
        val tokenWithNoExpiry = Jwts.builder()
            .subject(user.id.toString())
            .claim("username", userPrincipal.username)
            .claim("authorities", userPrincipal.authorities.map { it.authority })
            .issuer("ecommerce-rj")
            .issuedAt(Date(System.currentTimeMillis()))
            .signWith(secretKey)
            .compact()

        // Act
        val result = jwtUtils.validateJwtToken(tokenWithNoExpiry)

        // Assert
        assertFalse(result, "Should return false because security policy requires expiration")
    }

    @Test
    fun `validateJwtToken should return false when issuedAt claim is missing`() {
        val secretKey = Keys.hmacShaKeyFor(Decoders.BASE64.decode(jwtConfig.secret))

        // Create a token where issuedAt is intentionally omitted
        val tokenNoIssuedAt = Jwts.builder()
            .subject(user.id.toString())
            .claim("username", userPrincipal.username)
            .claim("authorities", userPrincipal.authorities.map { it.authority })
            .issuer("ecommerce-rj")
            .expiration(Date(System.currentTimeMillis() + 3600000))
            // .issuedAt() is NOT called
            .signWith(secretKey)
            .compact()

        // Act
        val result = jwtUtils.validateJwtToken(tokenNoIssuedAt)

        // Assert
        assertFalse(result, "Should return false because security policy requires issuedAt timestamp")
    }

    @Test
    fun `validateJwtToken should return false if authorities claim is missing`() {
        // Arrange
        val secretKey = Keys.hmacShaKeyFor(Decoders.BASE64.decode(jwtConfig.secret))
        val tokenWithEmptyClaims = Jwts.builder()
            .subject(user.id.toString())
            .claim("username", userPrincipal.username)
            .issuer("ecommerce-rj")
            .issuedAt(Date(System.currentTimeMillis()))
            .expiration(Date(System.currentTimeMillis() + jwtConfig.expirationMs))
            .signWith(secretKey)
            .compact()

        // Act
        val result = jwtUtils.validateJwtToken(tokenWithEmptyClaims)

        // Assert
        assertFalse(result, "Should return false because token has no authorities claim")
    }

    @Test
    fun `validateJwtToken should return false if username claim is missing`() {
        // Arrange
        val secretKey = Keys.hmacShaKeyFor(Decoders.BASE64.decode(jwtConfig.secret))
        val tokenWithEmptyClaims = Jwts.builder()
            .subject(user.id.toString())
            .claim("authorities", userPrincipal.authorities.map { it.authority })
            .issuer("ecommerce-rj")
            .issuedAt(Date(System.currentTimeMillis()))
            .expiration(Date(System.currentTimeMillis() + jwtConfig.expirationMs))
            .signWith(secretKey)
            .compact()

        // Act
        val result = jwtUtils.validateJwtToken(tokenWithEmptyClaims)

        // Assert
        assertFalse(result, "Should return false because token has no username claim")
    }

    @Test
    fun `validateJwtToken should return false if subject claim is missing`() {
        // Arrange
        val secretKey = Keys.hmacShaKeyFor(Decoders.BASE64.decode(jwtConfig.secret))
        val tokenWithEmptyClaims = Jwts.builder()
            .claim("username", userPrincipal.username)
            .claim("authorities", userPrincipal.authorities.map { it.authority })
            .issuer("ecommerce-rj")
            .issuedAt(Date(System.currentTimeMillis()))
            .expiration(Date(System.currentTimeMillis() + jwtConfig.expirationMs))
            .signWith(secretKey)
            .compact()

        // Act
        val result = jwtUtils.validateJwtToken(tokenWithEmptyClaims)

        // Assert
        assertFalse(result, "Should return false because token has no subject claim")
    }

    @Test
    fun `validateJwtToken should return false when subject is an empty string`() {
        val secretKey = Keys.hmacShaKeyFor(Decoders.BASE64.decode(jwtConfig.secret))

        val tokenWithEmptySubject = Jwts.builder()
            .subject("") // Present, but empty
            .claim("username", "test@example.com")
            .claim("authorities", listOf("ROLE_USER"))
            .issuer("ecommerce-rj")
            .issuedAt(Date())
            .expiration(Date(System.currentTimeMillis() + 3600000))
            .signWith(secretKey)
            .compact()

        // Act
        val result = jwtUtils.validateJwtToken(tokenWithEmptySubject)

        // Assert
        assertFalse(result, "Should return false because an empty string is not a valid User ID")
    }

    @Test
    fun `validateJwtToken should return false when subject is non-numeric`() {
        val secretKey = Keys.hmacShaKeyFor(Decoders.BASE64.decode(jwtConfig.secret))

        val tokenWithAlphaSubject = Jwts.builder()
            .subject("user-123") // Not null, but not a Long
            .claim("username", "test@example.com")
            .claim("authorities", listOf("ROLE_USER"))
            .issuer("ecommerce-rj")
            .issuedAt(Date())
            .expiration(Date(System.currentTimeMillis() + 3600000))
            .signWith(secretKey)
            .compact()

        // Act
        val result = jwtUtils.validateJwtToken(tokenWithAlphaSubject)

        // Assert
        assertFalse(result, "Should return false because 'user-123' cannot be converted to Long")
    }

}