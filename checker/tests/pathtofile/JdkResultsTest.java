import java.nio.file.Path;
import java.nio.file.StandardWatchEventKinds;
import java.nio.file.WatchEvent;
import java.nio.file.WatchKey;
import java.nio.file.WatchService;
import javax.tools.JavaFileObject;
import javax.tools.StandardJavaFileManager;
import javax.tools.StandardLocation;
import org.checkerframework.checker.pathtofile.qual.MaybeToFileSupported;

// JDK methods and fields whose Path results can be on a non-default file system.
public class JdkResultsTest {

  void fileManager(StandardJavaFileManager fm, JavaFileObject fo) {
    for (Path p : fm.getLocationAsPaths(StandardLocation.PLATFORM_CLASS_PATH)) {
      // :: error: (method.invocation)
      p.toFile();
    }
    // :: error: (method.invocation)
    fm.asPath(fo).toFile();
  }

  void watchEvents(WatchService watcher) throws InterruptedException {
    WatchKey key = watcher.take();
    for (WatchEvent<?> event : key.pollEvents()) {
      if (event.kind() == StandardWatchEventKinds.ENTRY_CREATE) {
        @SuppressWarnings("unchecked")
        WatchEvent<@MaybeToFileSupported Path> pathEvent =
            (WatchEvent<@MaybeToFileSupported Path>) event;
        // :: error: (method.invocation)
        pathEvent.context().toFile();
      }
    }
  }

  void watchEventKind() {
    // :: error: (assignment)
    WatchEvent.Kind<Path> kind = StandardWatchEventKinds.ENTRY_CREATE;
    WatchEvent.Kind<@MaybeToFileSupported Path> maybeKind = StandardWatchEventKinds.ENTRY_CREATE;
  }
}
