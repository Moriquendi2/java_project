/* Team 7: Hao Yang, Zexuan Li, Haolin Chen. */
package mia.parking.infrastructure.config;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.TimeUnit;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;
import mia.parking.infrastructure.persistence.DatabaseConnection;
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
        Files.createDirectories(project.resolve("config"));
        Files.copy(ApplicationPaths.resource("mia.xml"), project.resolve("config/mia.xml"));
        Path compiled = Path.of(ApplicationPathsChecks.class.getProtectionDomain().getCodeSource().getLocation().toURI());
        Path unrelated = Files.createDirectories(sandbox.resolve("unrelated working directory"));
        for (String output : new String[] {"out/classes", "out/checks", "out/production/java_project"}) {
            Path classes = Files.createDirectories(project.resolve(output));
            require(ApplicationPaths.root(classes).equals(project), "project root for " + output);
            try (var sources = Files.walk(compiled.resolve("mia"))) {
                for (Path source : sources.filter(Files::isRegularFile).filter(p -> p.toString().endsWith(".class")).toList()) {
                    Path target = classes.resolve(compiled.relativize(source));
                    Files.createDirectories(target.getParent()); Files.copy(source, target);
                }
            }
            probeStartup(classes, project, unrelated);
        }
        Path delivery = Files.createDirectories(sandbox.resolve("delivery with spaces"));
        Path jar = Files.createFile(delivery.resolve("project.jar"));
        require(ApplicationPaths.root(jar).equals(delivery), "JAR uses its own directory, not enclosing project");
        Path missingXml = delivery.resolve("config/mia.xml");
        try {
            SiteLayoutImporter.offlineTariff(missingXml);
            throw new AssertionError("Missing XML should fail");
        } catch (java.io.UncheckedIOException expected) {
            require(expected.getMessage().contains(missingXml.toString()), "missing XML reports actual path");
        }
        Files.createDirectories(delivery.resolve("config"));
        Files.copy(ApplicationPaths.resource("mia.xml"), missingXml);
        try (var archive = new JarOutputStream(Files.newOutputStream(jar)); var sources = Files.walk(compiled.resolve("mia"))) {
            for (Path source : sources.filter(Files::isRegularFile).filter(p -> p.toString().endsWith(".class")).toList()) {
                archive.putNextEntry(new JarEntry(compiled.relativize(source).toString().replace('\\', '/')));
                Files.copy(source, archive); archive.closeEntry();
            }
        }
        probeStartup(jar, delivery, unrelated);
        Path badConfig = sandbox.resolve("incomplete-database.properties");
        Files.writeString(badConfig, "jdbc.password=unused\n");
        try {
            DatabaseConnection.open(badConfig);
            throw new AssertionError("Incomplete database config must fail");
        } catch (java.io.IOException expected) {
            require(expected.getMessage().contains(badConfig.toString()), "configuration error reports actual path");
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

    /** Invokes the real entry point locator from each output layout with an unrelated working directory. */
    private static void probeStartup(Path classPath, Path expectedRoot, Path workingDirectory) throws Exception {
        String executable = Path.of(System.getProperty("java.home"), "bin", "java.exe").toString();
        Process process = new ProcessBuilder(executable, "-Djava.awt.headless=true", "-cp", classPath.toString(),
                "mia.parking.app.StartupChecks", "--paths", expectedRoot.toString())
                .directory(workingDirectory.toFile()).redirectErrorStream(true).start();
        try {
            require(process.waitFor(15, TimeUnit.SECONDS), "startup path probe timed out");
            String output = new String(process.getInputStream().readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
            require(process.exitValue() == 0, "actual startup path probe: " + output);
        } finally { if (process.isAlive()) process.destroyForcibly(); }
    }

    /** Fails the check with its scenario. 中文：断言失败时给出场景。 */
    private static void require(boolean passed, String scenario) {
        if (!passed) throw new AssertionError(scenario);
    }
}
