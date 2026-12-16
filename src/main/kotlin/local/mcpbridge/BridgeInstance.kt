package local.mcpbridge

import com.intellij.openapi.application.PathManager
import java.security.MessageDigest

/**
 * 이 Rider 인스턴스의 식별자.
 *
 * Rider를 두 개(예: 제한 계정과 사람 계정) 동시에 띄우면 신호/포트 파일을
 * 서로 가로채거나 덮어쓸 수 있다. 그래서 파일명에 인스턴스 식별자를 넣어
 * 인스턴스마다 신호/포트 파일이 갈라지게 한다.
 *
 * 식별자는 Windows 계정 이름 + IDE 설정 폴더(프로필) 경로 해시다.
 * 계정이 다르면 당연히 갈라지고, 같은 계정이라도 프로필이 다르면 갈라진다.
 * 프로세스 ID는 재시작마다 바뀌므로 식별자에 넣지 않고 포트 파일에만 적는다.
 */
object BridgeInstance {
    val account: String = sanitize(System.getProperty("user.name") ?: "unknown")

    val configPath: String = try {
        PathManager.getConfigPath()
    } catch (_: Exception) {
        ""
    }

    val id: String = "$account-${shortHash(configPath.ifBlank { account })}"

    val pid: Long = ProcessHandle.current().pid()

    private fun sanitize(s: String): String =
        s.replace(Regex("[^A-Za-z0-9._-]"), "_").ifBlank { "unknown" }

    private fun shortHash(s: String): String =
        MessageDigest.getInstance("SHA-256")
            .digest(s.lowercase().toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
            .take(8)
}
