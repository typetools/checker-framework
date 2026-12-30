import java.nio.file.FileSystem;
import java.nio.file.FileSystems;
import java.nio.file.Path;
import org.checkerframework.checker.pathtofile.qual.MaybeToFileSupported;
import org.checkerframework.checker.pathtofile.qual.ToFileSupported;
import org.checkerframework.dataflow.qual.SideEffectFree;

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

  static class Holder {
    @MaybeToFileSupported Path path = Path.of("a");
  }

  // h2 might be an alias of h1.
  void otherOperandAssignsAliasedField(Holder h1, Holder h2, @MaybeToFileSupported Path zip) {
    FileSystem defaultFs = FileSystems.getDefault();
    if (h1.path.getFileSystem() == ((h2.path = zip) != null ? defaultFs : defaultFs)) {
      // :: error: (method.invocation)
      h1.path.toFile();
    }
  }

  // a2 might be an alias of a1.
  void otherOperandAssignsAliasedArray(
      @MaybeToFileSupported Path[] a1,
      @MaybeToFileSupported Path[] a2,
      @MaybeToFileSupported Path zip) {
    FileSystem defaultFs = FileSystems.getDefault();
    if (a1[0].getFileSystem() == ((a2[0] = zip) != null ? defaultFs : defaultFs)) {
      // :: error: (method.invocation)
      a1[0].toFile();
    }
  }

  // Evaluating a lambda expression does not evaluate its body.
  void otherOperandAssignsInLambda(Holder h, @MaybeToFileSupported Path zip) {
    FileSystem defaultFs = FileSystems.getDefault();
    Runnable r;
    if (h.path.getFileSystem() == ((r = () -> h.path = zip) != null ? defaultFs : defaultFs)) {
      h.path.toFile();
    }
  }

  static @ToFileSupported FileSystem replacePath(Holder h, @MaybeToFileSupported Path zip) {
    h.path = zip;
    return FileSystems.getDefault();
  }

  @SideEffectFree
  static @ToFileSupported FileSystem sideEffectFreeDefault() {
    return FileSystems.getDefault();
  }

  static class Replacer {
    final @ToFileSupported FileSystem fs = FileSystems.getDefault();

    Replacer(Holder h, @MaybeToFileSupported Path zip) {
      h.path = zip;
    }
  }

  // The comparison tests the file system of the old value of h.path, not of zip.
  void laterOperandCallsMethod(Holder h, @MaybeToFileSupported Path zip) {
    if (h.path.getFileSystem() == replacePath(h, zip)) {
      // :: error: (method.invocation)
      h.path.toFile();
    }
  }

  void laterOperandCallsMethodNotEqual(Holder h, @MaybeToFileSupported Path zip) {
    if (h.path.getFileSystem() != replacePath(h, zip)) {
      return;
    }
    // :: error: (method.invocation)
    h.path.toFile();
  }

  // The called method might have access to the array.
  void laterOperandCallsMethodArray(
      @MaybeToFileSupported Path[] a, Holder h, @MaybeToFileSupported Path zip) {
    if (a[0].getFileSystem() == replacePath(h, zip)) {
      // :: error: (method.invocation)
      a[0].toFile();
    }
  }

  void laterOperandCallsConstructor(Holder h, @MaybeToFileSupported Path zip) {
    if (h.path.getFileSystem() == new Replacer(h, zip).fs) {
      // :: error: (method.invocation)
      h.path.toFile();
    }
  }

  // The method call precedes the evaluation of h.path.
  void earlierOperandCallsMethod(Holder h, @MaybeToFileSupported Path zip) {
    if (replacePath(h, zip) == h.path.getFileSystem()) {
      h.path.toFile();
    }
  }

  void laterOperandIsSideEffectFree(Holder h) {
    if (h.path.getFileSystem() == sideEffectFreeDefault()) {
      h.path.toFile();
    }
  }

  void laterOperandIsGetDefault(Holder h) {
    if (h.path.getFileSystem() == FileSystems.getDefault()) {
      h.path.toFile();
    }
  }

  // A method call cannot reassign a local variable of its caller.
  void laterOperandCallsMethodLocal(
      @MaybeToFileSupported Path p, Holder h, @MaybeToFileSupported Path zip) {
    if (p.getFileSystem() == replacePath(h, zip)) {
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
