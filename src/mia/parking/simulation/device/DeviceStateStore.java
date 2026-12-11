/* Team 7: Hao Yang, Zexuan Li, Haolin Chen. */
package mia.parking.simulation.device;

import java.io.*;
import java.nio.file.*;
import java.math.BigDecimal;
import java.util.*;
import mia.parking.core.port.*;

/** Independent simulated hardware evidence. 中文：独立于业务检查点的模拟现场证据。 */
public final class DeviceStateStore {
    private final Path path;
    /** Selects the hardware file. 中文：指定现场文件。 */
    public DeviceStateStore(Path path) { this.path = path; }
    /** Stores physical state and successful debit receipts. 中文：保存物理状态及成功扣款凭证。 */
    public record State(String airport, List<DeviceSpaceStatus> spaces, List<DeviceSnapshot> devices,
                        Map<String, BigDecimal> debits) implements Serializable { }
    /** Missing evidence is distinct from corrupt evidence. 中文：缺失与损坏必须区别处理。 */
    public Optional<State> load() {
        if (!Files.exists(path)) return Optional.empty();
        try (var input = new ObjectInputStream(Files.newInputStream(path))) {
            input.setObjectInputFilter(ObjectInputFilter.Config.createFilter(
                    "maxdepth=50;maxrefs=1000000;maxbytes=67108864;java.base/*;mia.parking.core.port.*;mia.parking.simulation.device.DeviceStateStore$State;!*"));
            return Optional.of((State) input.readObject());
        } catch (IOException | ClassNotFoundException | ClassCastException failure) {
            throw new IllegalStateException("Cannot read independent device evidence: " + path, failure);
        }
    }
    /** Publishes atomically before any core event. 中文：在上报核心事件前原子发布证据。 */
    public void save(State state) {
        Path temporary = path.resolveSibling(path.getFileName() + ".tmp");
        try {
            Files.createDirectories(path.toAbsolutePath().getParent());
            try (var file = new FileOutputStream(temporary.toFile()); var output = new ObjectOutputStream(file)) {
                output.writeObject(state); output.flush(); file.getFD().sync();
            }
            try { Files.move(temporary, path, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING); }
            catch(AtomicMoveNotSupportedException unsupported) { Files.move(temporary,path,StandardCopyOption.REPLACE_EXISTING); }
        } catch (IOException failure) { throw new IllegalStateException("Cannot save device evidence: " + path, failure); }
    }
}
