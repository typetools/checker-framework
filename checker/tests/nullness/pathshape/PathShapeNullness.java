// Tests how the Nullness Checker uses path shapes to refine the result of getParent() and related
// methods.

import java.io.File;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import org.checkerframework.checker.nullness.qual.HasName;
import org.checkerframework.checker.nullness.qual.HasParent;
import org.checkerframework.checker.nullness.qual.NonNull;

public class PathShapeNullness {

  void pathGetParent(Path top, @HasName Path name, @HasParent Path parent) {
    @NonNull Path p1 = parent.getParent();
    @NonNull Path p2 = name.toAbsolutePath().getParent();
    @NonNull Path p3 = Path.of("a").toAbsolutePath().getParent();
    @NonNull Path p4 = Path.of("a/b").getParent();
    // :: error: (assignment)
    @NonNull Path p5 = name.getParent();
    // :: error: (assignment)
    @NonNull Path p6 = top.toAbsolutePath().getParent();
    // :: error: (assignment)
    @NonNull Path p7 = Path.of("/").getParent();
  }

  void pathGetFileName(Path top, @HasName Path name) {
    @NonNull Path p1 = name.getFileName();
    @NonNull Path p2 = Path.of("a").getFileName();
    // :: error: (assignment)
    @NonNull Path p3 = top.getFileName();
    // :: error: (assignment)
    @NonNull Path p4 = Path.of("/").getFileName();
  }

  void fileGetParent(File top, @HasName File name) {
    @NonNull File f1 = name.getAbsoluteFile().getParentFile();
    @NonNull String s1 = name.getAbsoluteFile().getParent();
    @NonNull File f2 = new File("a/b").getParentFile();
    // :: error: (assignment)
    @NonNull File f3 = name.getParentFile();
    // :: error: (assignment)
    @NonNull String s2 = top.getAbsoluteFile().getParent();
  }

  void regularFile(Path p, File f) {
    if (Files.isRegularFile(p)) {
      p.toAbsolutePath().getParent().toString();
      p.getFileName().toString();
    }
    if (f.isFile()) {
      f.getAbsoluteFile().getParentFile().toString();
    }
    if (Files.isRegularFile(p, LinkOption.NOFOLLOW_LINKS)) {
      p.getFileName().toString();
    }
  }

  // A later argument reassigns the tested variable, so the refinement must not apply.
  void regularFileReassigned(Path p) {
    if (Files.isRegularFile(p, reassign(p = Path.of("/")))) {
      // :: error: (dereference.of.nullable)
      p.getFileName().toString();
    }
  }

  LinkOption reassign(Path p) {
    return LinkOption.NOFOLLOW_LINKS;
  }

  // A method that a later argument calls cannot reassign a local variable.
  void regularFileMethodCall(Path p) {
    if (Files.isRegularFile(p, reassignField())) {
      p.getFileName().toString();
    }
  }

  Path field = Path.of("a");

  LinkOption reassignField() {
    field = Path.of("/");
    return LinkOption.NOFOLLOW_LINKS;
  }

  void regularFileField() {
    if (Files.isRegularFile(field, LinkOption.NOFOLLOW_LINKS)) {
      field.getFileName().toString();
    }
  }

  // A method that a later argument calls reassigns the tested field, so the refinement must not
  // apply.
  void regularFileFieldReassigned() {
    if (Files.isRegularFile(field, reassignField())) {
      // :: error: (dereference.of.nullable)
      field.getFileName().toString();
    }
  }

  static Path staticField = Path.of("a");

  static LinkOption ownOption = LinkOption.NOFOLLOW_LINKS;

  static class Options {
    static final LinkOption OPT = initialize();

    static LinkOption initialize() {
      staticField = Path.of("/");
      return LinkOption.NOFOLLOW_LINKS;
    }
  }

  // Reading a static field of the enclosing class does not initialize a class.
  void regularFileOwnStaticField() {
    if (Files.isRegularFile(staticField, ownOption)) {
      staticField.getFileName().toString();
    }
  }

  // Reading `Options.OPT` might initialize `Options`, which reassigns the tested field, so the
  // refinement must not apply.
  void regularFileClassInitialization() {
    if (Files.isRegularFile(staticField, Options.OPT)) {
      // :: error: (dereference.of.nullable)
      staticField.getFileName().toString();
    }
  }

  // A class initializer cannot reassign a local variable.
  void regularFileClassInitializationLocal(Path p) {
    if (Files.isRegularFile(p, Options.OPT)) {
      p.getFileName().toString();
    }
  }

  void flow(Path p) {
    Path abs = p.resolve("a").toAbsolutePath();
    abs.getParent().toString();
    abs = Path.of("/");
    // :: error: (dereference.of.nullable)
    abs.getParent().toString();
  }

  // The qualifiers apply only to Path and File.
  // :: error: (anno.on.irrelevant)
  @HasParent String s = "";
}
