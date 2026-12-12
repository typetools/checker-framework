import java.io.IOException;
import java.nio.file.FileStore;
import java.nio.file.FileSystem;
import java.nio.file.FileSystems;
import java.nio.file.PathMatcher;
import java.nio.file.WatchService;
import java.nio.file.attribute.UserPrincipalLookupService;
import java.nio.file.spi.FileSystemProvider;
import java.util.Set;
import org.checkerframework.checker.pathtofile.qual.ToFileSupported;

// FileSystem and each of its subtypes default to @MaybeToFileSupported.
public class DefaultsTest {

  // A factory method, like Jimfs.newFileSystem(), whose declared return type is FileSystem.
  static FileSystem newFileSystem() {
    return FileSystems.getDefault();
  }

  void factory() {
    // :: error: (method.invocation)
    newFileSystem().getPath("a").toFile();
  }

  void fileSystemParameter(FileSystem fs) {
    // :: error: (method.invocation)
    fs.getPath("a").toFile();
  }

  void toFileSupportedFileSystemParameter(@ToFileSupported FileSystem fs) {
    fs.getPath("a").toFile();
  }

  void subclass(MyFileSystem fs) {
    // :: error: (method.invocation)
    fs.getPath("a").toFile();
  }

  void subclassAssignment(MyFileSystem fs) {
    // :: error: (assignment)
    @ToFileSupported FileSystem tfs = fs;
  }

  // A test-only subclass of FileSystem.
  abstract static class MyFileSystem extends FileSystem {
    MyFileSystem() {}

    @Override
    public FileSystemProvider provider() {
      return null;
    }

    @Override
    public void close() throws IOException {}

    @Override
    public boolean isOpen() {
      return true;
    }

    @Override
    public boolean isReadOnly() {
      return false;
    }

    @Override
    public String getSeparator() {
      return "/";
    }

    @Override
    public Iterable<FileStore> getFileStores() {
      return null;
    }

    @Override
    public Set<String> supportedFileAttributeViews() {
      return null;
    }

    @Override
    public PathMatcher getPathMatcher(String syntaxAndPattern) {
      return null;
    }

    @Override
    public UserPrincipalLookupService getUserPrincipalLookupService() {
      return null;
    }

    @Override
    public WatchService newWatchService() throws IOException {
      return null;
    }
  }

  // A constructor of a FileSystem subclass whose result is not top gets the framework's
  // diagnostics.
  abstract static class ToFileSupportedFileSystem extends FileSystem {
    @ToFileSupported
    // :: warning: (inconsistent.constructor.type) :: error: (super.invocation)
    ToFileSupportedFileSystem() {}
  }
}
