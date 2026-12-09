/* Team 7: Hao Yang, Zexuan Li, Haolin Chen. */
package mia.parking.infrastructure.recovery;

import java.io.IOException;
import java.io.FileOutputStream;
import java.io.ObjectInputFilter;
import java.io.ObjectInputStream;
import java.io.ObjectOutputStream;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Objects;
import java.util.Optional;
import mia.parking.core.domain.ParkingStateSnapshot;
import mia.parking.core.port.SnapshotStore;

/** Atomically stores the running cache on disk so a killed JVM can be restarted.
 * 中文：将运行缓存原子写入磁盘，支持 JVM 意外终止后的跨进程恢复。
 */
public final class FileSnapshotStore implements SnapshotStore {
    private static final String FORMAT = "MIA-PARKING-CACHE-2";
    private final Path file;

    /** Selects one snapshot file for one airport. 中文：指定机场对应的快照文件。 */
    public FileSnapshotStore(Path file) { this.file = Objects.requireNonNull(file).toAbsolutePath(); }

    /** Returns the selected file for the backup console. 中文：为备份控制台返回所选文件路径。 */
    @Override public String description() { return file.toString(); }

    /** Loads a complete snapshot or reports a damaged file. 中文：读取完整快照，损坏时给出明确错误。 */
    @Override public synchronized Optional<ParkingStateSnapshot> load() {
        if (!Files.exists(file)) return Optional.empty();
        try (ObjectInputStream input = new ObjectInputStream(Files.newInputStream(file))) {
            input.setObjectInputFilter(ObjectInputFilter.Config.createFilter(
                    "maxdepth=50;maxrefs=1000000;maxbytes=67108864;java.base/*;mia.parking.core.domain.*;mia.parking.core.port.*;!*"));
            if (!FORMAT.equals(input.readUTF())) throw new IOException("Unsupported snapshot format");
            Object value = input.readObject();
            if (!(value instanceof ParkingStateSnapshot snapshot))
                throw new IOException("Unexpected snapshot data");
            return Optional.of(snapshot);
        } catch (IOException | ClassNotFoundException failure) {
            throw new IllegalStateException("Cannot restore parking snapshot " + file + ": " + failure.getMessage(), failure);
        }
    }

    /** Replaces the old snapshot only after a complete write. 中文：完整写入后才替换旧快照。 */
    @Override public synchronized void save(ParkingStateSnapshot snapshot) {
        Objects.requireNonNull(snapshot);
        Path temporary = file.resolveSibling(file.getFileName() + ".tmp");
        try {
            Files.createDirectories(file.getParent());
            try (FileOutputStream bytes = new FileOutputStream(temporary.toFile());
                 ObjectOutputStream output = new ObjectOutputStream(bytes)) {
                output.writeUTF(FORMAT);
                output.writeObject(snapshot);
                output.flush();
                bytes.getFD().sync();
            }
            try {
                Files.move(temporary, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } catch (AtomicMoveNotSupportedException unsupported) {
                Files.move(temporary, file, StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (IOException failure) {
            throw new IllegalStateException("Cannot save parking snapshot " + file + ": " + failure.getMessage(), failure);
        } finally {
            try { Files.deleteIfExists(temporary); } catch (IOException ignored) { /* A later save can replace it. */ }
        }
    }
}
