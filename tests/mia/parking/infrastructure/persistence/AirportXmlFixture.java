/* Team 7: Hao Yang, Zexuan Li, Haolin Chen. */
package mia.parking.infrastructure.persistence;

import java.nio.file.Files;
import java.nio.file.Path;
import mia.parking.core.domain.AirportLayout;

/** Test-only access to the same parser used on JDBC startup, without expanding production APIs.
 * 中文：测试复用 JDBC 启动所用解析器，不扩展生产接口。
 */
public final class AirportXmlFixture {
    /** Utility fixture. 中文：测试工具不创建实例。 */
    private AirportXmlFixture() { }
    /** Reads the actual XML layout without a database. 中文：不依赖数据库读取真实 XML 布局。 */
    public static AirportLayout read(Path path) throws Exception { return AirportXml.read(Files.readString(path)).layout(); }
}
