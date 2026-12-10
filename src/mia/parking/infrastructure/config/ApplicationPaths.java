/* Team 7: Hao Yang, Zexuan Li, Haolin Chen. */
package mia.parking.infrastructure.config;

import java.net.URISyntaxException;
import java.nio.file.Files;
import java.nio.file.Path;

/** Locates external files consistently in the IDE, scripts and executable JAR.
 * 中文：统一定位 IDE、脚本和可执行 JAR 使用的外部资源目录。
 */
public final class ApplicationPaths {
    /** Utility class. 中文：路径工具类，不创建实例。 */
    private ApplicationPaths() { }

    /** Returns the project root for classes, or the executable JAR's directory.
     * 中文：类目录运行时返回项目根目录，JAR 运行时返回 JAR 所在目录。
     */
    public static Path root() {
        try {
            return root(Path.of(ApplicationPaths.class.getProtectionDomain()
                    .getCodeSource().getLocation().toURI()));
        } catch (URISyntaxException failure) {
            throw new IllegalStateException("Cannot locate application files.", failure);
        }
    }

    /** Resolves a code location without relying on the caller's working directory.
     * 中文：根据代码位置定位根目录，不依赖调用方的工作目录。
     */
    static Path root(Path codeLocation) {
        Path code = codeLocation.toAbsolutePath().normalize();
        if (Files.isRegularFile(code)) return code.getParent();
        for (Path candidate = code; candidate != null; candidate = candidate.getParent()) {
            if (Files.isDirectory(candidate.resolve("src"))
                    && Files.isDirectory(candidate.resolve("files"))) return candidate;
        }
        throw new IllegalStateException("Cannot locate project root containing src/ and files/ above " + code);
    }

    /** Resolves a file below the external files directory.
     * 中文：定位应用根目录 files/ 下的配置、依赖或运行数据。
     */
    public static Path resource(String relativePath) {
        return root().resolve("files").resolve(relativePath);
    }
}
