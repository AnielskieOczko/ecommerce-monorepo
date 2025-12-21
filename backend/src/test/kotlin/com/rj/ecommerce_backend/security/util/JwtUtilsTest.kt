package com.rj.ecommerce_backend.security.util

import com.rj.ecommerce_backend.TestFixtures
import com.rj.ecommerce_backend.security.config.JwtConfig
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
import org.springframework.security.core.Authentication
import org.springframework.security.core.context.SecurityContextHolder
import org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user
import java.util.Collections
import java.util.Date
import javax.crypto.SecretKey
import kotlin.test.Test

class JwtUtilsTest {
    // SUT (System Under Test)
    private lateinit var jwtUtils: JwtUtils
    private lateinit var jwtConfig: JwtConfig
    private lateinit var testFixtures: TestFixtures
    private lateinit var request: HttpServletRequest
    private lateinit var token: String

    @BeforeEach
    fun setUp() {
        SecurityContextHolder.setStrategyName(SecurityContextHolder.MODE_THREADLOCAL)
        SecurityContextHolder.clearContext()

        // 1. Setup Config as a MOCK
        jwtConfig = mockk<JwtConfig>()
        val testSecret = "dGVzdC1zZWNyZXQta2V5LXRoYXQtaXMtYXQtbGVhc3QtMjU2LWJpdHMtbG9uZy1mb3ItdGVzdGluZwo="

        every { jwtConfig.secret } returns testSecret
        every { jwtConfig.expirationMs } returns 3600000

        testFixtures = TestFixtures
        jwtUtils = JwtUtils(jwtConfig)

        // 2. Generate a valid token for use in requests
        val secretKey = Keys.hmacShaKeyFor(Decoders.BASE64.decode(jwtConfig.secret))
        val user = testFixtures.createTestUser()

        token = Jwts.builder()
            .subject(user.id.toString())
            .claim("username", "test@example.com")
            .issuedAt(Date())
            .expiration(Date(System.currentTimeMillis() + jwtConfig.expirationMs))
            .signWith(secretKey)
            .compact()

        // 3. Setup the Request Mock correctly
        request = mockk<HttpServletRequest>()

        // Mock getHeader (returns String) - This is what 99% of JWT filters use
        every { request.getHeader("Authorization") } returns "Bearer $token"

        // Mock getHeaders (returns Enumeration) - In case your code uses the plural version
        every { request.getHeaders("Authorization") } returns
                Collections.enumeration(listOf("Bearer $token"))

        // Mock headerNames (Optional, but good for robustness)
        every { request.headerNames } returns
                Collections.enumeration(listOf("Authorization"))
    }

    @AfterEach
    fun tearDown() {
        SecurityContextHolder.clearContext()
        clearAllMocks()
    }


    @Test
    fun `generateJwtToken should create a valid token with expected claims`() {

        // Arrange
        val user: User = testFixtures.createTestUser()
        val userPrincipal = testFixtures.createTestUserDetailsImpl(user)
        val authentication = mockk<Authentication>()

        every { authentication.principal } returns userPrincipal

        // Act
        val token = jwtUtils.generateJwtToken(authentication)

        // Assert
        assertNotNull(token)
        val userIdFromToken =  jwtUtils.getUserIdFromJwtToken(token)
        val userNameFromToken = jwtUtils.getUsernameFromJwtToken(token)
        val issuerFromToken = jwtUtils.getTokenClaims(token).issuer
        val authoritiesFromToken = jwtUtils.getTokenClaims(token)["authorities"]
        val expirationDateFromToken = jwtUtils.getTokenClaims(token)["exp"]

        assertEquals(userPrincipal.id.toString(), userIdFromToken.toString())
        assertEquals(userPrincipal.username, userNameFromToken.toString())
        assertEquals("ecommerce-rj", issuerFromToken.toString())
        assertEquals("[ROLE_USER]", authoritiesFromToken.toString())

        assertTrue(jwtUtils.validateJwtToken(token))

        println(authoritiesFromToken)
        println(expirationDateFromToken)



    }

    @Test
    fun `getUsernameFromJwtToken should return correct email from valid token`() {
        // Arrange
        val user = testFixtures.createTestUser()
        val userPrincipal = testFixtures.createTestUserDetailsImpl(user)
        val authentication = mockk<Authentication>()
        every { authentication.principal } returns userPrincipal

        // Act
        val token = jwtUtils.generateJwtToken(authentication)
        val userNameFromToken = jwtUtils.getUsernameFromJwtToken(token)

        // Assert
        assertNotNull(userNameFromToken)
        assertEquals(userPrincipal.username, userNameFromToken)

    }

    @Test
    fun `getUserIdFromJwtToken should return correct ID from subject`() {
        // Arrange
        val user = testFixtures.createTestUser()
        val userPrincipal = testFixtures.createTestUserDetailsImpl(user)
        val authentication = mockk<Authentication>()
        every { authentication.principal } returns userPrincipal

        // Act
        val token = jwtUtils.generateJwtToken(authentication)

        val userIdFromTokensSubject = jwtUtils.getTokenClaims(token).subject

        // Assert
        assertEquals(userPrincipal.id.toString(), userIdFromTokensSubject.toString())
    }

    @Test
    fun `getUserIdFromJwtToken should return null for non-numeric subject or invalid token`() {
        // Arrange
        val user = testFixtures.createTestUser()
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
        // 1. Arrange: Create a perfectly valid token using your utility
        val user = testFixtures.createTestUser()
        val auth = mockk<Authentication>()
        every { auth.principal } returns testFixtures.createTestUserDetailsImpl(user)
        val validToken = jwtUtils.generateJwtToken(auth)

        // 2. Tamper it: Change the last few characters of the signature
        val tamperedToken = validToken.substring(0, validToken.length - 4) + "abcd"

        // 3. Act
        val result = jwtUtils.getUsernameFromJwtToken(tamperedToken)

        // 4. Assert
        assertNull(result, "Should return null because the signature is invalid")
    }

    @Test
    fun `getUsernameFromJwtToken should return null when the token is expired`() {
        // Arrange: Create a token that expired 1 hour ago
        val secretKey = Keys.hmacShaKeyFor(Decoders.BASE64.decode(jwtConfig.secret))
        val user = testFixtures.createTestUser()
        val auth = mockk<Authentication>()
        every { auth.principal } returns testFixtures.createTestUserDetailsImpl(user)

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
        // Act
        val result = jwtUtils.getUsernameFromJwtToken("not-a-jwt-token")

        // Assert
        assertNull(result)
    }

    @Test
    fun `parseJwt should extract token from Authorization header`() {
        // Arrange

        // Act
        val extractedToken = jwtUtils.parseJwt(request)

        // Assert
        assertNotNull(extractedToken)
        assertEquals(extractedToken, token)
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



    @Test
    fun `validateJwtToken should return true for valid token`() {
        // Arrange
        val user = testFixtures.createTestUser()
        val authentication = mockk<Authentication>()
        val userPrincipal = testFixtures.createTestUserDetailsImpl(user)
        every { authentication.principal } returns userPrincipal

        val token = jwtUtils.generateJwtToken(authentication)

        // Act
        val result = jwtUtils.validateJwtToken(token)

        // Assert
        assertTrue(result, "Should return true if token is valid")
    }

    @Test
    fun `validateJwtToken should return false for tampered token`() {
        // Arrange
        val user = testFixtures.createTestUser()
        val authentication = mockk<Authentication>()
        val userPrincipal = testFixtures.createTestUserDetailsImpl(user)
        every { authentication.principal } returns userPrincipal

        // create valid token
        val token = jwtUtils.generateJwtToken(authentication)

        // poison token
        val tamperedToken = token.substring(0, token.length - 4) + "abcd"

        // Act
        val result = jwtUtils.validateJwtToken(tamperedToken)

        // Assert
        assertFalse(result, "Should return false if token is not valid.")
    }

    @Test
    fun `validateJwtToken should return false for an empty string`() {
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
            .subject("testUser")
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
    fun `validateJwtToken should return false when expiration claim is missing`() {
        val secretKey = Keys.hmacShaKeyFor(Decoders.BASE64.decode(jwtConfig.secret))
        val user = testFixtures.createTestUser()
        val authentication = mockk<Authentication>()
        val userPrincipal = testFixtures.createTestUserDetailsImpl(user)

        every { authentication.principal } returns userPrincipal

        val tokenWithNoExpiry = Jwts.builder()
            .subject(user.id.toString())
            .claim("username", userPrincipal.username)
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
    fun `validateJwtToken should return false for unsupported (unsigned) token`() {
        // Arrange: Create a "Plain" JWT (No signature)
        // Most parsers configured with .verifyWith() will treat this as Unsupported
        val user = testFixtures.createTestUser()
        val authentication = mockk<Authentication>()
        val userPrincipal = testFixtures.createTestUserDetailsImpl(user)

        every { authentication.principal } returns userPrincipal

        val unsignedToken = Jwts.builder()
            .subject(user.id.toString())
            .claim("username", userPrincipal.username)
            .issuer("ecommerce-rj")
            .issuedAt(Date(System.currentTimeMillis()))
            .compact()

        // Act
        val result = jwtUtils.validateJwtToken(unsignedToken)

        // Assert
        assertFalse(result, "Should return false because unsigned tokens are unsupported")
    }

    @Test
    fun `validateJwtToken should return false if authorities claim is missing`() {
        val secretKey = Keys.hmacShaKeyFor(Decoders.BASE64.decode(jwtConfig.secret))
        val user = testFixtures.createTestUser()
        val authentication = mockk<Authentication>()
        val userPrincipal = testFixtures.createTestUserDetailsImpl(user)

        every { authentication.principal } returns userPrincipal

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
        val secretKey = Keys.hmacShaKeyFor(Decoders.BASE64.decode(jwtConfig.secret))
        val user = testFixtures.createTestUser()
        val authentication = mockk<Authentication>()
        val userPrincipal = testFixtures.createTestUserDetailsImpl(user)

        every { authentication.principal } returns userPrincipal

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
        val secretKey = Keys.hmacShaKeyFor(Decoders.BASE64.decode(jwtConfig.secret))
        val user = testFixtures.createTestUser()
        val authentication = mockk<Authentication>()
        val userPrincipal = testFixtures.createTestUserDetailsImpl(user)

        every { authentication.principal } returns userPrincipal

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


}