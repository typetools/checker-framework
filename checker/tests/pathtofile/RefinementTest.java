import java.nio.file.FileSystem;
import java.nio.file.FileSystems;
import java.nio.file.Path;
import org.checkerframework.checker.pathtofile.qual.MaybeToFileSupported;

// Comparing p.getFileSystem() to the default file system refines p.
public class RefinementTest {

  void equalTo(@MaybeToFileSupported Path p) {
    if (p.getFileSystem() == FileSystems.getDefault()) {
      p.toFile();
    } else {
      // :: error: (method.invocation)
      p.toFile();
    }
    // :: error: (method.invocation)
    p.toFile();
  }

  void equalToReversed(@MaybeToFileSupported Path p) {
    if (FileSystems.getDefault() == p.getFileSystem()) {
      p.toFile();
    }
  }

  void notEqualTo(@MaybeToFileSupported Path p) {
    if (p.getFileSystem() != FileSystems.getDefault()) {
      // :: error: (method.invocation)
      p.toFile();
      throw new IllegalArgumentException();
    }
    p.toFile();
  }

  void equalsMethod(@MaybeToFileSupported Path p) {
    if (FileSystems.getDefault().equals(p.getFileSystem())) {
      p.toFile();
    }
  }

  // The equals() method of p's file system can return true for a different file system.
  void equalsMethodReversed(@MaybeToFileSupported Path p) {
    if (p.getFileSystem().equals(FileSystems.getDefault())) {
      // :: error: (method.invocation)
      p.toFile();
    }
  }

  // The receiver of equals() is not a file system.
  void equalsMethodNotFileSystem(@MaybeToFileSupported Path p) {
    Object dflt = FileSystems.getDefault();
    if (dflt.equals(p.getFileSystem())) {
      // :: error: (method.invocation)
      p.toFile();
    }
  }

  void notEqualsMethod(@MaybeToFileSupported Path p) {
    if (!FileSystems.getDefault().equals(p.getFileSystem())) {
      return;
    }
    p.toFile();
  }

  void localVariable(@MaybeToFileSupported Path p) {
    FileSystem defaultFs = FileSystems.getDefault();
    if (p.getFileSystem() == defaultFs) {
      p.toFile();
    }
  }

  // The comparison tests the file system of the old value of p, not of zip.
  void otherOperandAssigns(@MaybeToFileSupported Path p, @MaybeToFileSupported Path zip) {
    FileSystem defaultFs = FileSystems.getDefault();
    if (p.getFileSystem() == ((p = zip) != null ? defaultFs : defaultFs)) {
      // :: error: (method.invocation)
      p.toFile();
    }
  }

  void field(@MaybeToFileSupported Path p) {
    if (p.getFileSystem() == FileSystems.getDefault()) {
      this.f = p;
    }
    // :: error: (assignment)
    this.f = p;
  }

  Path f = Path.of("a");

  // The other file system says nothing about whether p supports toFile().
  void otherFileSystem(@MaybeToFileSupported Path p, FileSystem fs) {
    if (p.getFileSystem() == fs) {
      // :: error: (method.invocation)
      p.toFile();
    }
  }

  // The null literal is @ToFileSupported, but comparing to it does not refine p.
  void nullLiteral(@MaybeToFileSupported Path p) {
    if (p.getFileSystem() == null) {
      // :: error: (method.invocation)
      p.toFile();
    }
  }

  // Comparing to an unrelated object does not refine p.
  void otherComparison(@MaybeToFileSupported Path p, Path q) {
    if (p.equals(q)) {
      // :: error: (method.invocation)
      p.toFile();
    }
  }
}
