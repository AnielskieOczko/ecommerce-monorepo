package com.rj.ecommerce_backend

import com.rj.ecommerce_backend.api.shared.core.Address
import com.rj.ecommerce_backend.api.shared.core.Email
import com.rj.ecommerce_backend.api.shared.core.Money
import com.rj.ecommerce_backend.api.shared.core.Password
import com.rj.ecommerce_backend.api.shared.core.ProductDescription
import com.rj.ecommerce_backend.api.shared.core.ProductName
import com.rj.ecommerce_backend.api.shared.core.QuantityInStock
import com.rj.ecommerce_backend.api.shared.core.ZipCode
import com.rj.ecommerce_backend.api.shared.dto.security.request.LoginRequest
import com.rj.ecommerce_backend.api.shared.dto.security.request.TokenRefreshRequest
import com.rj.ecommerce_backend.api.shared.enums.Currency
import com.rj.ecommerce_backend.product.domain.Category
import com.rj.ecommerce_backend.product.domain.Product
import com.rj.ecommerce_backend.security.domain.RefreshToken
import com.rj.ecommerce_backend.security.service.UserDetailsImpl
import com.rj.ecommerce_backend.user.domain.Authority
import com.rj.ecommerce_backend.user.domain.User
import java.math.BigDecimal
import java.time.LocalDateTime
import java.util.UUID

object TestFixtures {

    fun createRefreshTokenRequest(token: String = "mocked-refresh-token"): TokenRefreshRequest {
        return TokenRefreshRequest(refreshToken = token)
    }

    fun createJwtToken(): String {
        return "mocked-jwt-token"
    }

    fun createRefreshToken(
            user: User = createTestUser(),
            token: String = UUID.randomUUID().toString(),
            expiryDate: LocalDateTime = LocalDateTime.now().plusDays(1)
    ): RefreshToken {
        return RefreshToken(user = user, token = token, expiryDate = expiryDate)
    }

    fun createTestUserDetailsImpl(user: User = createTestUser()): UserDetailsImpl {
        return UserDetailsImpl.build(user)
    }

    fun createTestUser(
            id: Long = 1L,
            email: String = "test@example.com",
            password: String = "encoded_password",
            firstName: String = "John",
            lastName: String = "Doe",
            isActive: Boolean = true
    ): User {

        val zipCode = ZipCode("11-555")
        val address =
                Address(
                        street = "Test Street 1",
                        city = "Test City 1",
                        zipCode = zipCode,
                        country = "PL"
                )

        val user =
                User(
                        firstName = firstName,
                        lastName = lastName,
                        email = Email(email),
                        password = Password(password),
                        isActive = isActive,
                        address = address,
                        authorities = mutableSetOf(Authority("ROLE_USER"))
                )
        user.id = id

        return user
    }

    fun createTestCategory(id: Long = 1L, name: String = "Test Category"): Category {
        val category =
                Category(
                        id = id,
                        name = name,
                )
        return category
    }

    fun createTestProduct(
            id: Long = 1L,
            name: String = "Test Product",
            description: String = "Test Product Description",
            quantity: Int = 1,
            price: BigDecimal = 1.0.toBigDecimal(),
            currency: String = "PLN",
    ): Product {

        val category = createTestCategory()

        val product =
                Product(
                        id = id,
                        name = ProductName(name),
                        description = ProductDescription(description),
                        unitPrice = Money(price, Currency.valueOf(currency)),
                        quantityInStock = QuantityInStock(quantity),
                        categories = mutableSetOf(category),
                )
        return product
    }

    fun createLoginRequest(
            email: String = "test@example.com",
            password: String = "password123"
    ): LoginRequest {
        return LoginRequest(email = email, password = password)
    }
}
