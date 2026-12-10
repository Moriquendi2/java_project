/* Team 7: Hao Yang, Zexuan Li, Haolin Chen. */
package mia.parking.infrastructure.config;

import java.nio.file.Files;
import java.nio.file.Path;
import mia.parking.infrastructure.persistence.SiteLayoutImporter;

/** Regression checks for IDE, script and delivery resource locations.
 * 中文：验证 IDE、脚本和交付目录的资源定位，防止启动路径回归。
 */
public final class ApplicationPathsChecks {
    /** Utility class. 中文：测试入口不创建实例。 */
    private ApplicationPathsChecks() { }

    /** Checks independent layouts without changing real snapshots or credentials.
     * 中文：使用独立目录检查资源路径，不修改实际快照和数据库配置。
     */
    public static void main(String[] args) throws Exception {
        Path actual = ApplicationPaths.root();
        require(Files.isRegularFile(ApplicationPaths.resource("mia.xml")), "real MIA XML");
        require(Files.isRegularFile(ApplicationPaths.resource("regional.xml")), "real regional XML");
        Path sandbox = Files.createTempDirectory(actual.resolve("out/checks"), "paths-");
        Path project = sandbox.resolve("project with spaces");
        Files.createDirectories(project.resolve("src"));
        Files.createDirectories(project.resolve("files"));
        for (String output : new String[] {"out/classes", "out/checks", "out/production/java_project"}) {
            Path classes = Files.createDirectories(project.resolve(output));
            require(ApplicationPaths.root(classes).equals(project), "project root for " + output);
        }
        Path delivery = Files.createDirectories(sandbox.resolve("delivery with spaces"));
        Path jar = Files.createFile(delivery.resolve("project.jar"));
        require(ApplicationPaths.root(jar).equals(delivery), "JAR uses its own directory, not enclosing project");
        Path missingXml = delivery.resolve("files/mia.xml");
        try {
            SiteLayoutImporter.offlineTariff(missingXml);
            throw new AssertionError("Missing XML should fail");
        } catch (java.io.UncheckedIOException expected) {
            require(expected.getMessage().contains(missingXml.toString()), "missing XML reports actual path");
        }
        Path detached = Files.createTempDirectory("mia-detached-classes-");
        try {
            ApplicationPaths.root(detached);
            throw new AssertionError("Detached classes must not borrow the working directory's files");
        } catch (IllegalStateException expected) {
            require(expected.getMessage().contains(detached.toString()), "missing project reports code location");
        } finally {
            Files.delete(detached);
        }
        System.out.println("PASS: script, checks, IDEA, JAR, spaces and missing-resource paths");
    }

    /** Fails the check with its scenario. 中文：断言失败时给出场景。 */
    private static void require(boolean passed, String scenario) {
        if (!passed) throw new AssertionError(scenario);
    }
}
