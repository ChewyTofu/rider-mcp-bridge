package local.mcpbridge

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * 중계 토큰 인증 케이스.
 * 토큰 값 자체는 단언 메시지에 넣지 않는다.
 */
class ProxyAuthTest {

    @Test
    fun `토큰이 없으면 어떤 헤더도 거부한다`() {
        val auth = ProxyAuth()
        assertNull(auth.currentToken)
        assertFalse(auth.isAuthorized(null))
        assertFalse(auth.isAuthorized(""))
        assertFalse(auth.isAuthorized("Bearer anything"))
    }

    @Test
    fun `헤더가 없거나 형식이 다르면 거부한다`() {
        val auth = ProxyAuth()
        val token = auth.rotate()
        assertFalse(auth.isAuthorized(null))
        assertFalse(auth.isAuthorized(""))
        assertFalse(auth.isAuthorized(token))
        assertFalse(auth.isAuthorized("Basic $token"))
        assertFalse(auth.isAuthorized("Bearer"))
        assertFalse(auth.isAuthorized("Bearer "))
    }

    @Test
    fun `틀린 토큰은 거부한다`() {
        val auth = ProxyAuth()
        val token = auth.rotate()
        assertFalse(auth.isAuthorized("Bearer wrong-token"))
        assertFalse(auth.isAuthorized("Bearer ${token.dropLast(1)}"))
        assertFalse(auth.isAuthorized("Bearer ${token}x"))
    }

    @Test
    fun `맞는 토큰은 허용한다`() {
        val auth = ProxyAuth()
        val token = auth.rotate()
        assertTrue(auth.isAuthorized("Bearer $token"))
        // 스킴 대소문자와 앞뒤 공백은 가리지 않는다.
        assertTrue(auth.isAuthorized("bearer $token"))
        assertTrue(auth.isAuthorized("  Bearer   $token  "))
    }

    @Test
    fun `회전하면 옛 토큰은 거부되고 새 토큰만 허용된다`() {
        val auth = ProxyAuth()
        val old = auth.rotate()
        assertTrue(auth.isAuthorized("Bearer $old"))
        val fresh = auth.rotate()
        assertNotEquals(old, fresh)
        assertFalse(auth.isAuthorized("Bearer $old"))
        assertTrue(auth.isAuthorized("Bearer $fresh"))
        assertEquals(fresh, auth.currentToken)
    }

    @Test
    fun `해제하면 그 토큰도 거부된다`() {
        val auth = ProxyAuth()
        val token = auth.rotate()
        auth.clear()
        assertNull(auth.currentToken)
        assertFalse(auth.isAuthorized("Bearer $token"))
    }

    @Test
    fun `토큰은 매번 다르고 충분히 길다`() {
        val auth = ProxyAuth()
        val tokens = (1..16).map { auth.rotate() }.toSet()
        assertEquals(16, tokens.size)
        // 32바이트 Base64url 무패딩 = 43자, URL 안전 문자만 쓴다.
        tokens.forEach { token ->
            assertEquals(43, token.length)
            assertTrue(token.all { it.isLetterOrDigit() || it == '-' || it == '_' })
        }
    }
}
