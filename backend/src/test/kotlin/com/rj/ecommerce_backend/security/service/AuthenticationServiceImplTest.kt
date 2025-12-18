package com.rj.ecommerce_backend.security.service

import com.rj.ecommerce_backend.TestFixtures
import com.rj.ecommerce_backend.api.shared.dto.security.request.LoginRequest
import com.rj.ecommerce_backend.api.shared.dto.security.response.AuthResponse
import com.rj.ecommerce_backend.security.domain.RefreshToken
import com.rj.ecommerce_backend.security.exception.TokenRefreshException
import com.rj.ecommerce_backend.security.exception.UserAuthenticationException
import com.rj.ecommerce_backend.security.util.JwtUtils
import io.mockk.*
import jakarta.servlet.http.HttpServletRequest
import jakarta.servlet.http.HttpServletResponse
import kotlin.test.Test
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.assertThrows
import org.springframework.security.authentication.AuthenticationManager
import org.springframework.security.authentication.BadCredentialsException
import org.springframework.security.core.Authentication
import org.springframework.security.core.context.SecurityContextHolder
import java.time.LocalDateTime

class AuthenticationServiceImplTest {

    // SUT (System Under Test)
    private lateinit var authenticationService: AuthenticationServiceImpl

    private lateinit var authenticationManager: AuthenticationManager
    private lateinit var request: HttpServletRequest
    private lateinit var response: HttpServletResponse
    private lateinit var jwtUtils: JwtUtils
    private lateinit var refreshTokenService: RefreshTokenService
    private lateinit var logoutService: LogoutService
    private lateinit var testFixtures: TestFixtures

    @BeforeEach
    fun setUp() {

        // Initialize the SecurityContext strategy for the test thread
        SecurityContextHolder.setStrategyName(SecurityContextHolder.MODE_THREADLOCAL)
        SecurityContextHolder.clearContext()

        authenticationManager = mockk<AuthenticationManager>()
        jwtUtils = mockk<JwtUtils>()
        refreshTokenService = mockk()
        logoutService = mockk()
        testFixtures = TestFixtures
        request = mockk<HttpServletRequest>()
        response = mockk<HttpServletResponse>()

        authenticationService =
                AuthenticationServiceImpl(
                        authenticationManager,
                        jwtUtils,
                        refreshTokenService,
                        logoutService
                )
    }

    @AfterEach
    fun tearDown() {
        SecurityContextHolder.clearContext()
        clearAllMocks()
    }

    @Test
    fun shouldReturnAuthResponseWhenUserIsAuthenticated() {

        // Arrange
        val email: String = "test@example.com"
        val password: String = "password123"
        val loginRequest = LoginRequest(email, password)
        val authentication = mockk<Authentication>()
        val user = testFixtures.createTestUser()

        every { authenticationManager.authenticate(any()) } returns authentication
        every { authentication.principal } returns testFixtures.createTestUserDetailsImpl()
        every { authentication.isAuthenticated } returns true
        every { authentication.authorities } returns mutableListOf()
        every { refreshTokenService.createRefreshToken(any()) } returns
                testFixtures.createRefreshToken(user)
        every { jwtUtils.generateJwtToken(any()) } returns testFixtures.createJwtToken()

        // Act
        val authResponse: AuthResponse = authenticationService.authenticateUser(loginRequest)

        // Assert
        assertNotNull(authResponse)
        assertNotNull(authResponse.token)
        assertNotNull(authResponse.refreshToken)
        assertEquals(email, authResponse.email)
        assertEquals("Bearer", authResponse.type)
        assertNotNull(authResponse.id)

        // Verify the side effect: the authentication was saved to the SecurityContext
        assertEquals(authentication, SecurityContextHolder.getContext().authentication)
    }

    @Test
    fun `should throw UserAuthenticationException when credentials are invalid`() {
        // Arrange
        val email: String = "test@example.com"
        val password: String = "wrong password"
        val loginRequest = LoginRequest(email, password)

        every { authenticationManager.authenticate(any()) } throws
                BadCredentialsException("Invalid email or password.")

        // Act & Assert
        val exception =
                assertThrows<UserAuthenticationException> {
                    authenticationService.authenticateUser(loginRequest)
                }

        assertEquals(exception.message, "Invalid email or password.")
    }

    @Test
    fun `should return AuthResponse when provided valid refresh token`() {

        // Arrange
        val user = testFixtures.createTestUser()
        val refreshTokenRequest = testFixtures.createRefreshTokenRequest()
        val fixedToken = "fixed-refresh-token"
        val refreshToken = testFixtures.createRefreshToken(user, token = fixedToken)

        every { refreshTokenService.verifyRefreshToken(any()) } returns refreshToken
        every { jwtUtils.generateJwtToken(any()) } returns testFixtures.createJwtToken()
        every { refreshTokenService.createRefreshToken(any()) } returns refreshToken

        // Ack
        val authResponse: AuthResponse = authenticationService.refreshToken(refreshTokenRequest)

        // Assert
        assertNotNull(authResponse)
        assertNotNull(authResponse.refreshToken)
        assertEquals(fixedToken, authResponse.refreshToken)
    }

    @Test
    fun `should throw TokenRefreshException when provided unknown refresh token`() {
        // Arrange
        val refreshTokenRequest = testFixtures.createRefreshTokenRequest()

        every { refreshTokenService.verifyRefreshToken(any()) } throws
                TokenRefreshException("Invalid refresh token.")

        // Act & Assert
        val exception =
                assertThrows<TokenRefreshException> {
                    authenticationService.refreshToken(refreshTokenRequest)
                }
        assertEquals(exception.message, "Invalid refresh token.")
    }

    @Test
    fun `should throw TokenRefreshException when provided expired refresh token`() {
        // Arrange
        val refreshTokenRequest = testFixtures.createRefreshTokenRequest()

        every { refreshTokenService.verifyRefreshToken(any()) } throws
                TokenRefreshException("Refresh token expired.")

        // Act & Assert
        val exception =
                assertThrows<TokenRefreshException> {
                    authenticationService.refreshToken(refreshTokenRequest)
                }
        assertEquals(exception.message, "Refresh token expired.")
    }

    @Test
    fun `handle email update, should logout, re-authenticate and return new access tokens`() {

        // Arrange
        // 1. Prep. data
        val user = testFixtures.createTestUser()
        val currentPassword: String = "currentPassword"

        // setup old authentication (before email change)
        val currentAuthentication: Authentication = mockk<Authentication>()
        every { currentAuthentication.isAuthenticated } returns true
        every { currentAuthentication.name } returns "old@example.com"

        // 2. Security context setup
        val securityContext = SecurityContextHolder.createEmptyContext()
        securityContext.authentication = currentAuthentication
        SecurityContextHolder.setContext(securityContext)

        // Stub logout service
        every { logoutService.logout(any(), any(), any()) } returns Unit

        // 3. Re-authentication
        val newAuthentication = mockk<Authentication>()
        val mockPrincipal = UserDetailsImpl.build(user)

        every { authenticationManager.authenticate(any()) } returns newAuthentication
        every { newAuthentication.principal } returns mockPrincipal

        // 4. Setup tokens
        val mockRefreshToken = RefreshToken(user, "new-refresh-token", LocalDateTime.now().plusMinutes(5))
        every { refreshTokenService.createRefreshToken(any()) } returns mockRefreshToken
        every { jwtUtils.generateJwtToken(any()) } returns testFixtures.createJwtToken()
        every { refreshTokenService.createRefreshToken(user.id!!) } returns mockRefreshToken

        // Act
        // 5. trigger email update
        val result = authenticationService.handleEmailUpdate(user, currentPassword, request, response)

        // Assert
        // 6. Validate result

        assertNotNull(result)
        assertEquals("new-refresh-token", result.refreshToken)

        verify(exactly = 1) { logoutService.logout(any(), any(), currentAuthentication) }

        // check if security context updated
        assertEquals(newAuthentication, SecurityContextHolder.getContext().authentication)

    }

    @Test
    fun `handle email update, should throw IllegalStateException when user id is null`() {
        // Arrange
        val user = testFixtures.createTestUser()
        user.id = null
        val currentPassword: String = "currentPassword"

        // Act & Assert
        val ex = assertThrows<IllegalStateException> {
            authenticationService.handleEmailUpdate(user, currentPassword, request, response)
        }

        assertTrue(ex.message!!.contains("User ID cannot be null when updating email for user:"))

        verify(exactly = 0) { logoutService.logout(any(), any(), any()) }
        verify(exactly = 0) { authenticationManager.authenticate(any()) }

    }

    @Test
    fun `handleEmailUpdate should skip logout when no user is currently authenticated`() {
        // Arrange
        SecurityContextHolder.clearContext()
        val user = testFixtures.createTestUser()

        // Stub happy path for everything after logout
        val newAuth = mockk<Authentication>()
        every { authenticationManager.authenticate(any()) } returns newAuth
        every { newAuth.principal } returns UserDetailsImpl.build(user)
        every { jwtUtils.generateJwtToken(any()) } returns testFixtures.createJwtToken()
        every { refreshTokenService.createRefreshToken(userId = user.id!!) } returns mockk(relaxed = true)

        // Act
        authenticationService.handleEmailUpdate(user, "password", request, response)

        // Assert
        verify(exactly = 0) { logoutService.logout(any(), any(), any()) }
        verify(exactly = 1) {authenticationManager.authenticate(any()) }
    }

    @Test
    fun `handleEmailUpdate should throw UserAuthenticationException when current password is wrong`() {
        // Arrange
        val user = testFixtures.createTestUser()

        val currentAuth = mockk<Authentication>()
        every { currentAuth.isAuthenticated } returns true
        every { currentAuth.name } returns "old@example.com" // Stubbed for the logout check

        SecurityContextHolder.getContext().authentication = currentAuth
        every { logoutService.logout(any(), any(), any()) } returns Unit

        // Simulate the authentication manager failing
        every {
            authenticationManager.authenticate(any())
        } throws BadCredentialsException("Invalid credentials")

        // Act & Assert
        val ex = assertThrows<UserAuthenticationException> {
            authenticationService.handleEmailUpdate(user, "wrong-password", request, response)
        }

        // Note the message change to match your Service implementation
        assertEquals("Invalid credentials provided for email update.", ex.message)
        assertTrue(ex.cause is BadCredentialsException)
    }
    @Test
    fun `handleEmailUpdate should throw generic exception when re-auth fails unexpectedly`() {
        // Arrange
        val user = testFixtures.createTestUser()

        every {
            authenticationManager.authenticate(any())
        } throws RuntimeException("Data base time out.")

        // Act and Assert
        val exception = assertThrows<RuntimeException> {
            authenticationService.handleEmailUpdate(user, "wrong-password", request, response)
        }

        assertEquals("Authentication failed with new email.", exception.message)
        assertTrue(exception.cause is RuntimeException)
    }

    @Test
    fun `handleEmailUpdate should skip logout when current user is anonymous`() {
        // Arrange
        val anonymousAuth = mockk<Authentication>()
        every { anonymousAuth.isAuthenticated } returns true
        every { anonymousAuth.name } returns "anonymousUser" // The magic string
        SecurityContextHolder.getContext().authentication = anonymousAuth

        val user = testFixtures.createTestUser()
        // Stub happy path for everything after logout
        val newAuth = mockk<Authentication>()
        every { authenticationManager.authenticate(any()) } returns newAuth
        every { newAuth.principal } returns UserDetailsImpl.build(user)
        every { jwtUtils.generateJwtToken(any()) } returns testFixtures.createJwtToken()
        every { refreshTokenService.createRefreshToken(userId = user.id!!) } returns mockk(relaxed = true)

        // Act
        authenticationService.handleEmailUpdate(user, "password", request, response)

        // Assert
        verify(exactly = 0) { logoutService.logout(any(), any(), any()) }
    }

}
