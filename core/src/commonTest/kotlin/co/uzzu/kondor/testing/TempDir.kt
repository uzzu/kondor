package co.uzzu.kondor.testing

import kotlinx.io.files.Path
import kotlinx.io.files.SystemFileSystem
import kotlinx.io.files.SystemTemporaryDirectory
import kotlin.random.Random

/** Creates a new empty directory under the system's temporary directory. */
fun createTempDir(prefix: String = "kondor-test"): Path {
    val dir = Path(SystemTemporaryDirectory, "$prefix-${Random.nextLong().toULong()}")
    SystemFileSystem.createDirectories(dir)
    return dir
}
