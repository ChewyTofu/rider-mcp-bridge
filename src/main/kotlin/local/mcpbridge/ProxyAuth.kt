package local.mcpbridge

import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64

/**
 * 중계 프록시 토큰 인증.
 *
 * 토큰은 프록시를 시작할 때마다 새로 만들고(회전), 중지하면 버린다.
 * 값은 인스턴스 상태 파일의 `token=` 줄로만 전달하고 로그에 남기지 않는다.
 * 상태 파일은 Rider를 실행한 제한 계정의 폴더(신호 폴더 또는 프로젝트 폴더)에
 * 놓이므로, 그 폴더를 읽을 수 있는 쪽만 토큰을 안다.
 * 클라이언트는 `Authorization: Bearer <token>` 헤더로 보낸다.
 * 헤더가 없거나 값이 다르면 프록시는 401로 거부하고 내부로 전달하지 않는다.
 *
 * IntelliJ API에 의존하지 않는 순수 로직이라 단위 테스트로 케이스를 고정한다.
 */
class ProxyAuth {
    @Volatile
    var currentToken: String? = null
        private set

    /** 새 토큰을 만들어 현재 토큰으로 교체하고 반환한다. 옛 토큰은 즉시 무효다. */
    @Synchronized
    fun rotate(): String {
        val bytes = ByteArray(TOKEN_BYTES)
        SecureRandom().nextBytes(bytes)
        val token = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
        currentToken = token
        return token
    }

    /** 현재 토큰을 버린다. 이후에는 어떤 헤더도 통과하지 못한다. */
    @Synchronized
    fun clear() {
        currentToken = null
    }

    /**
     * `Authorization` 헤더 값이 현재 토큰과 맞는지 본다.
     * 토큰이 없거나(중지 상태) 헤더가 없거나 형식이 다르면 거부한다.
     * 비교는 길이가 달라도 시간 차이가 나지 않게 상수 시간으로 한다.
     */
    fun isAuthorized(authorizationHeader: String?): Boolean {
        val expected = currentToken ?: return false
        val presented = bearerToken(authorizationHeader) ?: return false
        return MessageDigest.isEqual(
            presented.toByteArray(Charsets.UTF_8),
            expected.toByteArray(Charsets.UTF_8),
        )
    }

    companion object {
        /** 256비트. Base64url로 적으면 43자다. */
        private const val TOKEN_BYTES = 32

        /** `Bearer <token>` 형식에서 토큰만 뽑는다. 스킴 대소문자는 가리지 않는다. */
        fun bearerToken(authorizationHeader: String?): String? {
            val header = authorizationHeader?.trim() ?: return null
            val space = header.indexOf(' ')
            if (space <= 0) return null
            if (!header.substring(0, space).equals("Bearer", ignoreCase = true)) return null
            return header.substring(space + 1).trim().ifBlank { null }
        }
    }
}
