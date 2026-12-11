import java.io.File;
import java.net.URI;
import java.nio.file.FileSystem;
import java.nio.file.FileSystems;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.WatchEvent;
import java.nio.file.WatchKey;
import java.nio.file.WatchService;
import org.checkerframework.checker.pathtofile.qual.MaybeToFileSupported;
import org.checkerframework.checker.pathtofile.qual.PolyToFileSupported;
import org.checkerframework.checker.pathtofile.qual.ToFileSupported;

// User-defined implementations of Path.
public class PathImplementationTest {

  // Implements every abstract method of Path except getFileSystem().  The visitor does not check
  // an abstract class.
  abstract static class AbstractTestPath implements Path {
    @MaybeToFileSupported
    AbstractTestPath() {}

    @Override
    public boolean isAbsolute() {
      return false;
    }

    @Override
    public @PolyToFileSupported Path getRoot(@PolyToFileSupported AbstractTestPath this) {
      return null;
    }

    @Override
    public @PolyToFileSupported Path getFileName(@PolyToFileSupported AbstractTestPath this) {
      return this;
    }

    @Override
    public @PolyToFileSupported Path getParent(@PolyToFileSupported AbstractTestPath this) {
      return null;
    }

    @Override
    public int getNameCount() {
      return 1;
    }

    @Override
    public @PolyToFileSupported Path getName(
        @PolyToFileSupported AbstractTestPath this, int index) {
      return this;
    }

    @Override
    public @PolyToFileSupported Path subpath(
        @PolyToFileSupported AbstractTestPath this, int beginIndex, int endIndex) {
      return this;
    }

    @Override
    public boolean startsWith(@MaybeToFileSupported Path other) {
      return false;
    }

    @Override
    public boolean endsWith(@MaybeToFileSupported Path other) {
      return false;
    }

    @Override
    public @PolyToFileSupported Path normalize(@PolyToFileSupported AbstractTestPath this) {
      return this;
    }

    @Override
    public @PolyToFileSupported Path resolve(
        @PolyToFileSupported AbstractTestPath this, @PolyToFileSupported Path other) {
      return other;
    }

    @Override
    public @PolyToFileSupported Path relativize(
        @PolyToFileSupported AbstractTestPath this, @PolyToFileSupported Path other) {
      return other;
    }

    @Override
    public URI toUri() {
      return null;
    }

    @Override
    public @PolyToFileSupported Path toAbsolutePath(@PolyToFileSupported AbstractTestPath this) {
      return this;
    }

    @Override
    public @PolyToFileSupported Path toRealPath(
        @PolyToFileSupported AbstractTestPath this, LinkOption... options) {
      return this;
    }

    @Override
    public WatchKey register(
        WatchService watcher, WatchEvent.Kind<?>[] events, WatchEvent.Modifier... modifiers) {
      return null;
    }

    @Override
    public int compareTo(@MaybeToFileSupported Path other) {
      return 0;
    }
  }

  // Inherits Path.toFile(), and getFileSystem() returns the default file system for a
  // @ToFileSupported receiver.
  static class PolyFileSystemPath extends AbstractTestPath {
    @Override
    public @PolyToFileSupported FileSystem getFileSystem(
        @PolyToFileSupported PolyFileSystemPath this) {
      return FileSystems.getDefault();
    }
  }

  // Inherits Path.toFile(), and getFileSystem() always returns the default file system.
  static class DefaultFileSystemPath extends AbstractTestPath {
    @Override
    public @ToFileSupported FileSystem getFileSystem() {
      return FileSystems.getDefault();
    }
  }

  // Inherits Path.toFile(), which throws because getFileSystem() might not return the default
  // file system.
  // :: error: (tofile.implementation.inherited)
  static class OtherFileSystemPath extends AbstractTestPath {
    FileSystem fs = FileSystems.getDefault();

    @Override
    // :: error: (override.return)
    public @MaybeToFileSupported FileSystem getFileSystem() {
      return fs;
    }
  }

  static class ThrowingPath extends PolyFileSystemPath {
    @Override
    // :: error: (tofile.implementation.is.uoe)
    public File toFile() {
      throw new UnsupportedOperationException();
    }
  }

  // The constructor returns @MaybeToFileSupported, so toFile() may throw.
  static class ThrowingMaybePath extends PolyFileSystemPath {
    @MaybeToFileSupported
    ThrowingMaybePath() {}

    @Override
    public File toFile() {
      throw new UnsupportedOperationException();
    }
  }

  // The visitor issues no tofile.implementation.is.uoe error for an abstract class.
  abstract static class AbstractThrowingPath extends PolyFileSystemPath {
    AbstractThrowingPath() {}

    @Override
    public File toFile() {
      throw new UnsupportedOperationException();
    }
  }

  // Inherits a toFile() implementation that throws.
  // :: error: (tofile.implementation.is.uoe)
  static class ConcreteThrowingPath extends AbstractThrowingPath {}

  // Its toFile() throws, but its body is not `throw new UnsupportedOperationException(...)`.
  static class IndirectlyThrowingPath extends PolyFileSystemPath {
    @MaybeToFileSupported
    IndirectlyThrowingPath() {}

    @Override
    public File toFile() {
      throw unsupported();
    }

    static UnsupportedOperationException unsupported() {
      return new UnsupportedOperationException();
    }
  }

  // Inherits toFile() from a class whose constructor returns @MaybeToFileSupported, so its
  // constructor cannot return @ToFileSupported.
  static class IndirectlyThrowingSubclassPath extends IndirectlyThrowingPath {
    IndirectlyThrowingSubclassPath() {
      // :: error: (super.invocation)
      super();
    }
  }

  // Declares toFile(), so its constructor can return @ToFileSupported.
  static class ImplementingSubclassPath extends IndirectlyThrowingPath {
    ImplementingSubclassPath() {
      super();
    }

    @Override
    public File toFile() {
      return new File("a");
    }
  }

  // A @PolyToFileSupported constructor returns a @ToFileSupported object for a @ToFileSupported
  // argument.
  static class PolyConstructorThrowingPath extends PolyFileSystemPath {
    @PolyToFileSupported
    PolyConstructorThrowingPath(@PolyToFileSupported Path base) {}

    @Override
    // :: error: (tofile.implementation.is.uoe)
    public File toFile() {
      throw new UnsupportedOperationException();
    }
  }

  // A @PolyToFileSupported constructor, and the inherited default toFile() throws because
  // getFileSystem() might not return the default file system.
  // :: error: (tofile.implementation.inherited)
  static class PolyConstructorOtherFileSystemPath extends AbstractTestPath {
    @PolyToFileSupported
    PolyConstructorOtherFileSystemPath(@PolyToFileSupported Path base) {}

    @Override
    // :: error: (override.return)
    public @MaybeToFileSupported FileSystem getFileSystem() {
      return null;
    }
  }

  // getFileSystem() returns a type variable whose bound is @MaybeToFileSupported.
  abstract static class GenericFileSystemPath<F extends @MaybeToFileSupported FileSystem>
      extends AbstractTestPath {
    F fs;

    @Override
    // :: error: (override.return)
    public F getFileSystem() {
      return fs;
    }
  }

  // Inherits Path.toFile(), and specializes the result of getFileSystem() as @ToFileSupported.
  static class SupportedGenericFileSystemPath
      extends GenericFileSystemPath<@ToFileSupported FileSystem> {
    @PolyToFileSupported
    SupportedGenericFileSystemPath(@PolyToFileSupported Path base) {}
  }

  // Inherits Path.toFile(), and the result of getFileSystem() is @MaybeToFileSupported.
  // :: error: (tofile.implementation.inherited)
  static class UnsupportedGenericFileSystemPath
      extends GenericFileSystemPath<@MaybeToFileSupported FileSystem> {
    @PolyToFileSupported
    UnsupportedGenericFileSystemPath(@PolyToFileSupported Path base) {}
  }

  // Declares toFile(), but does not implement Path.
  static class ThrowingToFileBase {
    public File toFile() {
      throw new UnsupportedOperationException();
    }
  }

  // Implements every abstract method of Path, and getFileSystem() always returns the default file
  // system.
  interface DefaultFileSystemPathInterface extends Path {
    @Override
    default @ToFileSupported FileSystem getFileSystem() {
      return FileSystems.getDefault();
    }

    @Override
    default boolean isAbsolute() {
      return false;
    }

    @Override
    default @PolyToFileSupported Path getRoot(
        @PolyToFileSupported DefaultFileSystemPathInterface this) {
      return null;
    }

    @Override
    default @PolyToFileSupported Path getFileName(
        @PolyToFileSupported DefaultFileSystemPathInterface this) {
      return this;
    }

    @Override
    default @PolyToFileSupported Path getParent(
        @PolyToFileSupported DefaultFileSystemPathInterface this) {
      return null;
    }

    @Override
    default int getNameCount() {
      return 1;
    }

    @Override
    default @PolyToFileSupported Path getName(
        @PolyToFileSupported DefaultFileSystemPathInterface this, int index) {
      return this;
    }

    @Override
    default @PolyToFileSupported Path subpath(
        @PolyToFileSupported DefaultFileSystemPathInterface this, int beginIndex, int endIndex) {
      return this;
    }

    @Override
    default boolean startsWith(@MaybeToFileSupported Path other) {
      return false;
    }

    @Override
    default boolean endsWith(@MaybeToFileSupported Path other) {
      return false;
    }

    @Override
    default @PolyToFileSupported Path normalize(
        @PolyToFileSupported DefaultFileSystemPathInterface this) {
      return this;
    }

    @Override
    default @PolyToFileSupported Path resolve(
        @PolyToFileSupported DefaultFileSystemPathInterface this, @PolyToFileSupported Path other) {
      return other;
    }

    @Override
    default @PolyToFileSupported Path relativize(
        @PolyToFileSupported DefaultFileSystemPathInterface this, @PolyToFileSupported Path other) {
      return other;
    }

    @Override
    default URI toUri() {
      return null;
    }

    @Override
    default @PolyToFileSupported Path toAbsolutePath(
        @PolyToFileSupported DefaultFileSystemPathInterface this) {
      return this;
    }

    @Override
    default @PolyToFileSupported Path toRealPath(
        @PolyToFileSupported DefaultFileSystemPathInterface this, LinkOption... options) {
      return this;
    }

    @Override
    default WatchKey register(
        WatchService watcher, WatchEvent.Kind<?>[] events, WatchEvent.Modifier... modifiers) {
      return null;
    }

    @Override
    default int compareTo(@MaybeToFileSupported Path other) {
      return 0;
    }
  }

  // Inherits toFile() from a superclass that does not implement Path.  That toFile(), not the
  // default Path.toFile(), implements Path.toFile().
  // :: error: (tofile.implementation.is.uoe)
  static class InheritsThrowingToFilePath extends ThrowingToFileBase
      implements DefaultFileSystemPathInterface {}

  // Implements toFile() without throwing.
  static class ImplementingPath extends AbstractTestPath {
    @Override
    // :: error: (override.return)
    public @MaybeToFileSupported FileSystem getFileSystem() {
      return null;
    }

    @Override
    public File toFile() {
      return new File("a");
    }
  }

  // An overriding method must annotate a Path parameter as the JDK does.
  abstract static class UnannotatedParameterPath extends AbstractTestPath {
    @Override
    // :: error: (override.param)
    public Path resolve(Path other) {
      return other;
    }
  }

  void use() {
    new PolyFileSystemPath().toFile();
    new DefaultFileSystemPath().toFile();
    // :: error: (method.invocation)
    new ThrowingMaybePath().toFile();
  }
}
