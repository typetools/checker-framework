package org.checkerframework.framework.stub;

import com.github.javaparser.ast.CompilationUnit;
import com.github.javaparser.ast.Node;
import com.github.javaparser.ast.StubUnit;
import com.github.javaparser.ast.body.BodyDeclaration;
import com.github.javaparser.ast.body.ConstructorDeclaration;
import com.github.javaparser.ast.body.FieldDeclaration;
import com.github.javaparser.ast.body.MethodDeclaration;
import com.github.javaparser.ast.body.Parameter;
import com.github.javaparser.ast.body.TypeDeclaration;
import com.github.javaparser.ast.body.VariableDeclarator;
import com.github.javaparser.ast.type.ClassOrInterfaceType;
import com.github.javaparser.ast.type.PrimitiveType;
import com.github.javaparser.ast.type.VoidType;
import com.github.javaparser.ast.type.WildcardType;
import com.github.javaparser.ast.visitor.SimpleVoidVisitor;
import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;
import javax.lang.model.element.Element;
import javax.lang.model.element.ElementKind;
import javax.lang.model.element.ExecutableElement;
import javax.lang.model.element.TypeElement;
import javax.lang.model.element.VariableElement;
import javax.lang.model.util.Types;
import org.checkerframework.checker.nullness.qual.Nullable;
import org.checkerframework.checker.signature.qual.FullyQualifiedName;
import org.checkerframework.javacutil.BugInCF;

/** Utility class for annotation files (stub files and ajava files). */
public class AnnotationFileUtil {

  /** Do not instantiate. */
  private AnnotationFileUtil() {
    throw new Error("Do not instantiate");
  }

  /**
   * The types of files that can contain annotations. Also indicates the file's source, such as from
   * the JDK, built in, or from the command line.
   *
   * <p>Stub files have extension ".astub". Ajava files have extension ".ajava".
   */
  public enum AnnotationFileType {
    /** Stub file in the annotated JDK. */
    JDK_STUB,
    /** Stub file built into a checker. */
    BUILTIN_STUB,
    /** Stub file provided on command line. */
    COMMAND_LINE_STUB,
    /** Ajava file being parsed as if it is a stub file. */
    AJAVA_AS_STUB,
    /** Ajava file provided on command line. */
    AJAVA;

    /**
     * Returns true if this represents a stub file.
     *
     * @return true if this represents a stub file
     */
    public boolean isStub() {
      return switch (this) {
        case JDK_STUB, BUILTIN_STUB, COMMAND_LINE_STUB, AJAVA_AS_STUB -> true;
        case AJAVA -> false;
        default -> throw new BugInCF("unhandled case " + this);
      };
    }

    /**
     * Returns true if this annotation file is built-in (not provided on the command line).
     *
     * @return true if this annotation file is built-in (not provided on the command line)
     */
    public boolean isBuiltIn() {
      return switch (this) {
        case JDK_STUB, BUILTIN_STUB -> true;
        case COMMAND_LINE_STUB, AJAVA_AS_STUB, AJAVA -> false;
        default -> throw new BugInCF("unhandled case " + this);
      };
    }

    /**
     * Returns true if this annotation file was provided on the command line (not built-in).
     *
     * @return true if this annotation file was provided on the command line (not built-in)
     */
    public boolean isCommandLine() {
      return switch (this) {
        case JDK_STUB, BUILTIN_STUB -> false;
        case COMMAND_LINE_STUB, AJAVA_AS_STUB, AJAVA -> true;
        default -> throw new BugInCF("unhandled case " + this);
      };
    }
  }

  /**
   * Finds the type declaration with the given class name in a StubUnit.
   *
   * @param className fully qualified name of the type declaration to find
   * @param indexFile a StubUnit to search
   * @return the declaration in {@code indexFile} with {@code className} if it exists, null
   *     otherwise
   */
  /*package-private*/ static @Nullable TypeDeclaration<?> findDeclaration(
      String className, StubUnit indexFile) {
    int indexOfDot = className.lastIndexOf('.');

    if (indexOfDot == -1) {
      // classes not within a package needs to be the first in the index file
      CompilationUnit cu = indexFile.getCompilationUnits().get(0);
      assert !cu.getPackageDeclaration().isPresent();
      return findDeclaration(className, cu);
    }

    String packageName = className.substring(0, indexOfDot);
    String simpleName = className.substring(indexOfDot + 1);

    for (CompilationUnit cu : indexFile.getCompilationUnits()) {
      if (cu.getPackageDeclaration().isPresent()
          && cu.getPackageDeclaration().get().getNameAsString().equals(packageName)) {
        TypeDeclaration<?> type = findDeclaration(simpleName, cu);
        if (type != null) {
          return type;
        }
      }
    }

    // Couldn't find it
    return null;
  }

  /*package-private*/ static TypeDeclaration<?> findDeclaration(
      TypeElement type, StubUnit indexFile) {
    return findDeclaration(type.getQualifiedName().toString(), indexFile);
  }

  /*package-private*/ static @Nullable FieldDeclaration findDeclaration(
      VariableElement field, StubUnit indexFile) {
    TypeDeclaration<?> type = findDeclaration((TypeElement) field.getEnclosingElement(), indexFile);
    if (type == null) {
      return null;
    }

    for (BodyDeclaration<?> member : type.getMembers()) {
      if (!(member instanceof FieldDeclaration decl)) {
        continue;
      }
      for (VariableDeclarator var : decl.getVariables()) {
        if (toString(var).equals(field.getSimpleName().toString())) {
          return decl;
        }
      }
    }
    return null;
  }

  /*package-private*/ static @Nullable BodyDeclaration<?> findDeclaration(
      ExecutableElement method, StubUnit indexFile) {
    TypeDeclaration<?> type =
        findDeclaration((TypeElement) method.getEnclosingElement(), indexFile);
    if (type == null) {
      return null;
    }

    String methodRep = toString(method);

    for (BodyDeclaration<?> member : type.getMembers()) {
      if (member instanceof MethodDeclaration md) {
        if (toString(md).equals(methodRep)) {
          return member;
        }
      } else if (member instanceof ConstructorDeclaration cd) {
        if (toString(cd).equals(methodRep)) {
          return member;
        }
      }
    }
    return null;
  }

  /*package-private*/ static @Nullable TypeDeclaration<?> findDeclaration(
      String simpleName, CompilationUnit cu) {
    for (TypeDeclaration<?> type : cu.getTypes()) {
      if (simpleName.equals(type.getNameAsString())) {
        return type;
      }
    }
    // Couldn't find it
    return null;
  }

  /*package-private*/ static String toString(MethodDeclaration method) {
    return ElementPrinter.toString(method);
  }

  /*package-private*/ static String toString(ConstructorDeclaration constructor) {
    return ElementPrinter.toString(constructor);
  }

  /*package-private*/ static String toString(VariableDeclarator field) {
    return field.getNameAsString();
  }

  /*package-private*/ static String toString(FieldDeclaration field) {
    assert field.getVariables().size() == 1;
    return toString(field.getVariables().get(0));
  }

  /*package-private*/ static String toString(VariableElement element) {
    assert element.getKind().isField();
    return element.getSimpleName().toString();
  }

  /**
   * Returns a string representation of the given element, or null.
   *
   * @param element an Element
   * @return a string representation of the given element, or null
   */
  /*package-private*/ static @Nullable String toString(Element element) {
    if (element instanceof ExecutableElement ee) {
      return toString(ee);
    } else if (element instanceof VariableElement ve) {
      return toString(ve);
    } else {
      return null;
    }
  }

  /**
   * A qualified name, split into the part before the last period and the part after it.
   *
   * @param typeName the part before the last period
   * @param memberName the part after the last period; the name of a field or method of {@code
   *     typeName}
   */
  public record QualifiedName(@FullyQualifiedName String typeName, String memberName) {}

  /**
   * Splits a name (which comes from an import statement) into the part before the last period and
   * the part after the last period.
   *
   * @param imported the name to split
   * @return the type name and the member name
   */
  @SuppressWarnings("signature") // string parsing
  public static QualifiedName partitionQualifiedName(String imported) {
    int lastDot = imported.lastIndexOf('.');
    @FullyQualifiedName String typeName = imported.substring(0, lastDot);
    String memberName = imported.substring(lastDot + 1);
    return new QualifiedName(typeName, memberName);
  }

  private static final class ElementPrinter extends SimpleVoidVisitor<Void> {
    public static String toString(Node n) {
      ElementPrinter printer = new ElementPrinter();
      n.accept(printer, null);
      return printer.getOutput();
    }

    private final StringBuilder sb = new StringBuilder();

    public String getOutput() {
      return sb.toString();
    }

    @Override
    public void visit(ConstructorDeclaration n, Void arg) {
      sb.append("<init>");

      sb.append('(');
      if (n.getParameters() != null) {
        for (Iterator<Parameter> i = n.getParameters().iterator(); i.hasNext(); ) {
          Parameter p = i.next();
          p.accept(this, arg);

          if (i.hasNext()) {
            sb.append(',');
          }
        }
      }
      sb.append(')');
    }

    @Override
    public void visit(MethodDeclaration n, Void arg) {
      sb.append(n.getName());

      sb.append('(');
      if (n.getParameters() != null) {
        for (Iterator<Parameter> i = n.getParameters().iterator(); i.hasNext(); ) {
          Parameter p = i.next();
          p.accept(this, arg);

          if (i.hasNext()) {
            sb.append(',');
          }
        }
      }
      sb.append(')');
    }

    @Override
    public void visit(Parameter n, Void arg) {
      n.getType().accept(this, arg);
      if (n.isVarArgs()) {
        sb.append("[]");
      }
    }

    // Types
    @Override
    public void visit(ClassOrInterfaceType n, Void arg) {
      sb.append(n.getName());
    }

    @Override
    public void visit(PrimitiveType n, Void arg) {
      switch (n.getType()) {
        case BOOLEAN -> sb.append("boolean");
        case BYTE -> sb.append("byte");
        case CHAR -> sb.append("char");
        case DOUBLE -> sb.append("double");
        case FLOAT -> sb.append("float");
        case INT -> sb.append("int");
        case LONG -> sb.append("long");
        case SHORT -> sb.append("short");
        default -> throw new BugInCF("AnnotationFileUtil: unknown type: " + n.getType());
      }
    }

    @Override
    public void visit(com.github.javaparser.ast.type.ArrayType n, Void arg) {
      n.getComponentType().accept(this, arg);
      sb.append("[]");
    }

    @Override
    public void visit(VoidType n, Void arg) {
      sb.append("void");
    }

    @Override
    public void visit(WildcardType n, Void arg) {
      // We don't write type arguments
      // TODO: Why?
      throw new BugInCF("AnnotationFileUtil: don't print type args");
    }
  }

  /**
   * Returns the file system location that a path names. Looks for it as an absolute path or
   * relative to the current directory, then relative to the {@code user.dir} system property, then
   * relative to the {@code test.src} system property (which jtreg sets to the directory that
   * contains the test).
   *
   * @param location a relative or absolute path
   * @return the file or directory that {@code location} names, or null if none exists
   */
  public static @Nullable File findFileSystemLocation(String location) {
    File file = new File(location);
    if (file.exists()) {
      return file;
    }
    if (file.isAbsolute()) {
      return null;
    }

    file = new File(System.getProperty("user.dir"), location);
    if (file.exists()) {
      return file;
    }

    String testSrc = System.getProperty("test.src");
    if (testSrc != null) {
      file = new File(testSrc, location);
      if (file.exists()) {
        return file;
      }
    }

    return null;
  }

  /**
   * Returns the entries in an archive whose names end with the given string, keyed by their
   * normalized names (see {@link #normalizeEntryName}), which use "/" as the separator. As in a
   * search of an archive for annotation files, an entry is omitted if any component of its name is
   * hidden (starts with "."). An entry whose name refers to a location outside the archive's root,
   * such as {@code ../p/Foo.ajava}, is also omitted.
   *
   * <p>Several entries may have the same normalized name, such as {@code p/Foo.ajava} and {@code
   * ./p/Foo.ajava}. All of them are in the list for that name, so that the client can report the
   * ambiguity rather than silently choosing one of them. Each entry's resource retains the entry's
   * original name, for reading and for diagnostics.
   *
   * <p>This method does not read the contents of any entry, and the returned resources hold no open
   * file handle. Each resource reopens the archive and reads its entry when its {@link
   * AnnotationFileResource#getInputStream} method is called. If the entry cannot be read, that
   * method throws an exception, so that the client reports the error when it reads the resource.
   *
   * @param archive a JAR or ZIP archive
   * @param nameEnding the end of the name of each entry to return
   * @return a map from each normalized name to the entries in {@code archive} that have that
   *     normalized name and whose names end with {@code nameEnding}, in the order they appear in
   *     the archive
   * @throws IOException if {@code archive} cannot be opened
   */
  public static Map<String, List<AnnotationFileResource>> archiveEntries(
      File archive, String nameEnding) throws IOException {
    Map<String, List<AnnotationFileResource>> result = new LinkedHashMap<>();
    try (JarFile file = new JarFile(archive)) {
      Iterator<JarEntry> entries = file.entries().asIterator();
      for (int position = 0; entries.hasNext(); position++) {
        String entryName = entries.next().getName();
        if (hasHiddenComponent(entryName) || !entryName.endsWith(nameEnding)) {
          continue;
        }
        String normalizedName = normalizeEntryName(entryName);
        if (normalizedName != null) {
          result
              .computeIfAbsent(normalizedName, k -> new ArrayList<>(1))
              .add(new LazyArchiveEntryResource(archive, entryName, position));
        }
      }
    }
    return result;
  }

  /**
   * An entry in a JAR or ZIP archive, whose contents are read only when {@link #getInputStream} is
   * called. The entry is identified by its position in the archive, rather than only by its name,
   * because an archive may contain several entries with the same name. If the archive has been
   * rewritten so that the entry at that position has a different name, then the entry is identified
   * by its name, provided that exactly one entry has that name.
   */
  private static class LazyArchiveEntryResource implements AnnotationFileResource {
    /** The JAR or ZIP archive. */
    private final File archive;

    /** The name of the entry in the archive. */
    private final String entryName;

    /** The position of the entry among all the entries of the archive, starting at 0. */
    private final int position;

    /**
     * Creates a resource for the given entry of the given archive.
     *
     * @param archive the JAR or ZIP archive
     * @param entryName the name of the entry in the archive
     * @param position the position of the entry among all the entries of the archive, starting at 0
     */
    LazyArchiveEntryResource(File archive, String entryName, int position) {
      this.archive = archive;
      this.entryName = entryName;
      this.position = position;
    }

    @Override
    public String getDescription() {
      return archive.getPath() + "!" + entryName;
    }

    @Override
    public InputStream getInputStream() throws IOException {
      // Opening the archive reads its whole central directory, so stepping through the entries
      // to `position` adds no more than a constant factor to the cost of each read.  A client
      // reads an ajava file once per compilation unit, so the archive's entries are not kept.
      try (JarFile jarFile = new JarFile(archive)) {
        // An entry named `entryName` that is not at `position`, and the number of such entries.
        JarEntry movedEntry = null;
        int numMovedEntries = 0;
        Iterator<JarEntry> entries = jarFile.entries().asIterator();
        for (int i = 0; entries.hasNext(); i++) {
          JarEntry entry = entries.next();
          if (!entry.getName().equals(entryName)) {
            continue;
          }
          if (i == position) {
            return new ByteArrayInputStream(readEntry(jarFile, entry));
          }
          movedEntry = entry;
          numMovedEntries++;
        }
        // The archive was rewritten after its entries were listed.
        if (movedEntry != null && numMovedEntries == 1) {
          return new ByteArrayInputStream(readEntry(jarFile, movedEntry));
        }
        throw new IOException(
            (numMovedEntries == 0 ? "no entry " : "multiple entries ")
                + entryName
                + " in "
                + archive.getPath());
      }
    }
  }

  /**
   * Returns the given archive entry name, normalized: empty and {@code .} components are removed,
   * and each {@code ..} component is removed along with the component before it. For example, each
   * of {@code ./p/Foo.ajava}, {@code p//Foo.ajava}, and {@code p/q/../Foo.ajava} normalizes to
   * {@code p/Foo.ajava}. A name without such components is returned unchanged.
   *
   * @param entryName the name of an archive entry, which uses "/" as the separator
   * @return the normalized name, or null if {@code entryName} refers to a location outside the
   *     archive's root, such as {@code ../Foo.ajava}
   */
  static @Nullable String normalizeEntryName(String entryName) {
    ArrayDeque<String> components = new ArrayDeque<>();
    for (String component : entryName.split("/", -1)) {
      if (component.equals("..")) {
        if (components.isEmpty()) {
          return null;
        }
        components.removeLast();
      } else if (!component.isEmpty() && !component.equals(".")) {
        components.addLast(component);
      }
    }
    return String.join("/", components);
  }

  /**
   * Runs {@code action} on each annotation file of type {@code fileType} at the given file system
   * location. Passes the files under a directory in order of their names, and the entries in an
   * archive in the order that the archive stores them.
   *
   * <p>If {@code location} is a file, then it is used if it is an archive (see {@link #isArchive})
   * or if {@link #isUsableNamedFile} returns true for it. If {@code location} is a directory or
   * archive, then a file or entry within it is used if its name ends with the extension of {@code
   * fileType} ({@code .astub} for a stub file or {@code .ajava} for an ajava file) and no component
   * of its path within the directory or archive is hidden (see {@link #isHidden}). An example of a
   * hidden file is the {@code ._Foo.astub} metadata file that macOS adds to archives and to non-Mac
   * file systems. An archive within a directory is not read. Such an archive is passed to {@code
   * skippedAction} if it contains an annotation file of type {@code fileType} or if it cannot be
   * opened. If {@code location} is an archive that cannot be opened, or if {@code location} or a
   * directory within it cannot be listed, then {@code action} is passed a resource whose {@link
   * AnnotationFileResource#getInputStream} throws an exception, so the client reports the error
   * rather than treating the archive or directory as empty.
   *
   * <p>During one call, this method searches each directory at most once and passes each annotation
   * file to {@code action} at most once, even if symbolic links make the directory or file
   * reachable along several paths, such as a link {@code stubs/loop} whose target is {@code stubs}
   * or a link {@code stubs/B.astub} whose target is {@code A.astub}. It does not follow a symbolic
   * link to a directory that contains the real path of {@code location} (its absolute path with no
   * symbolic links), such as a link {@code stubs/up} whose target is {@code ..}, because doing so
   * would search the siblings of {@code location} and everything under them.
   *
   * @param location a file or directory that was named explicitly, such as in the {@code -Astubs}
   *     command-line option or by a checker's {@code @StubFiles} annotation
   * @param fileType type of annotation files to pass to {@code action}
   * @param action the operation to perform on each annotation file
   * @param skippedAction the operation to perform on each archive within the directory {@code
   *     location} that is not read and that might contain an annotation file of type {@code
   *     fileType}
   */
  public static void forEachAnnotationFile(
      File location,
      AnnotationFileType fileType,
      Consumer<AnnotationFileResource> action,
      Consumer<File> skippedAction) {
    Set<Path> visitedPaths = new HashSet<>();
    // Treat each directory that contains the real path of `location` as already searched, so that
    // the recursive call does not follow a symbolic link to it.
    for (Path ancestor = realPath(location).getParent();
        ancestor != null;
        ancestor = ancestor.getParent()) {
      visitedPaths.add(ancestor);
    }
    forEachAnnotationFile(
        location, fileType, /* wasFoundBySearch= */ false, action, skippedAction, visitedPaths);
  }

  /**
   * Returns true if {@code name} ends with {@code .astub} or {@code .ajava}, depending on {@code
   * fileType}.
   *
   * @param name a file name or path, or the name of an archive entry
   * @param fileType a type of annotation file
   * @return true if {@code name} ends with the file name extension of {@code fileType}
   */
  private static boolean hasAnnotationFileExtension(String name, AnnotationFileType fileType) {
    return name.endsWith(fileType.isStub() ? ".astub" : ".ajava");
  }

  /**
   * Returns true if {@code name} is the name of a hidden file or directory.
   *
   * @param name a file or directory name, without any directory component
   * @return true if {@code name} is the name of a hidden file or directory
   */
  private static boolean isHidden(String name) {
    // The special names `.` and `..` are not hidden.
    return name.startsWith(".") && !name.equals(".") && !name.equals("..");
  }

  /**
   * Returns true if any component of the name of the given archive entry is hidden (starts with
   * ".").
   *
   * @param entryName the name of an archive entry, such as {@code java/lang/String.astub}
   * @return true if any component of {@code entryName} is hidden
   */
  private static boolean hasHiddenComponent(String entryName) {
    // Archive entry names use "/" as the separator on every platform.
    for (String component : entryName.split("/", -1)) {
      if (isHidden(component)) {
        return true;
      }
    }
    return false;
  }

  /**
   * Returns true if the archive entry whose name is {@code entryName} is an annotation file of type
   * {@code fileType}: no component of its name is hidden, and it has the file name extension of
   * {@code fileType}.
   *
   * @param entryName the name of an archive entry, such as {@code java/lang/String.astub}
   * @param fileType a type of annotation file
   * @return true if the given archive entry is an annotation file of type {@code fileType}
   */
  private static boolean isArchiveEntryAnnotationFile(
      String entryName, AnnotationFileType fileType) {
    return !hasHiddenComponent(entryName) && hasAnnotationFileExtension(entryName, fileType);
  }

  /**
   * Returns true if {@code name} is the name of a JAR or ZIP archive file, ignoring case.
   *
   * @param name a file name
   * @return true if {@code name} is the name of a JAR or ZIP archive file
   */
  public static boolean isArchive(String name) {
    String lowercaseName = name.toLowerCase(Locale.ROOT);
    return lowercaseName.endsWith(".jar") || lowercaseName.endsWith(".zip");
  }

  /**
   * Returns true if a file that the user named explicitly, and that is not an archive, should be
   * used as an annotation file of type {@code fileType}. Every ajava file, and no stub file, must
   * end with {@code .ajava}. Unlike a file found by searching, a named file is used even if it is
   * hidden (its name starts with ".").
   *
   * @param path a file name or path
   * @param fileType the type of annotation file that the user supplied
   * @return true if the named file should be used
   */
  static boolean isUsableNamedFile(String path, AnnotationFileType fileType) {
    return path.endsWith(".ajava") != fileType.isStub();
  }

  /**
   * Returns true if the given archive contains an annotation file of type {@code fileType}, or if
   * it cannot be opened, so its contents are unknown.
   *
   * @param archive a JAR or ZIP archive
   * @param fileType a type of annotation file
   * @return true if {@code archive} contains an annotation file of type {@code fileType} or cannot
   *     be opened
   */
  private static boolean mightContainAnnotationFile(File archive, AnnotationFileType fileType) {
    try (JarFile jarFile = new JarFile(archive)) {
      Iterator<JarEntry> entries = jarFile.entries().asIterator();
      while (entries.hasNext()) {
        if (isArchiveEntryAnnotationFile(entries.next().getName(), fileType)) {
          return true;
        }
      }
      return false;
    } catch (IOException e) {
      return true;
    }
  }

  /**
   * Returns the contents of an entry in an archive.
   *
   * @param archive an open JAR or ZIP archive
   * @param entry an entry in {@code archive}
   * @return the contents of {@code entry}
   * @throws IOException if the entry cannot be read
   */
  private static byte[] readEntry(JarFile archive, JarEntry entry) throws IOException {
    try (InputStream in = archive.getInputStream(entry)) {
      if (in == null) {
        throw new IOException("no entry " + entry.getName() + " in " + archive.getName());
      }
      return in.readAllBytes();
    }
  }

  /**
   * Returns the given entry of the given archive, as an annotation file resource.
   *
   * @param archive a JAR or ZIP archive
   * @param jarFile {@code archive}, open
   * @param entry the entry of {@code archive} to read
   * @return a resource that holds the contents of {@code entry}, or a resource whose {@link
   *     AnnotationFileResource#getInputStream} throws an exception if {@code entry} cannot be read
   */
  private static AnnotationFileResource archiveEntry(
      File archive, JarFile jarFile, JarEntry entry) {
    try {
      return new JarEntryAnnotationFileResource(
          archive, entry.getName(), readEntry(jarFile, entry));
    } catch (IOException e) {
      return unreadableResource(archive.getPath() + "!" + entry.getName(), e);
    }
  }

  /**
   * Returns the given exception, wrapped as an annotation file resource whose {@link
   * AnnotationFileResource#getInputStream} throws the exception. The client reports the error when
   * it reads the resource.
   *
   * @param description a description of the resource
   * @param e the exception that occurred when reading the resource
   * @return an annotation file resource whose {@code getInputStream} method throws {@code e}
   */
  private static AnnotationFileResource unreadableResource(String description, IOException e) {
    return new AnnotationFileResource() {
      @Override
      public String getDescription() {
        return description;
      }

      @Override
      public InputStream getInputStream() throws IOException {
        throw e;
      }
    };
  }

  /**
   * Runs {@code action} on each annotation file of type {@code fileType} at the given file system
   * location, as described in {@link #forEachAnnotationFile(File, AnnotationFileType, Consumer,
   * Consumer)}.
   *
   * @param location a file or directory that was named explicitly, or that was found by searching a
   *     directory
   * @param fileType type of annotation files to pass to {@code action}
   * @param wasFoundBySearch true if {@code location} was found by searching a directory, rather
   *     than being named explicitly (such as in the {@code -Astubs} command-line option or by a
   *     checker's {@code @StubFiles} annotation). A file named explicitly is used if {@link
   *     #isUsableNamedFile} returns true for it. A hidden file or directory found by searching is
   *     skipped, and an archive found by searching is not read.
   * @param action the operation to perform on each annotation file
   * @param skippedAction the operation to perform on each archive found by searching a directory
   *     that might contain an annotation file of type {@code fileType}
   * @param visitedPaths the directories already searched, the directories that contain the
   *     explicitly named location, and the annotation files already passed to {@code action}, as
   *     real paths (see {@link #realPath}); this method does not search any of these directories or
   *     pass any of these files to {@code action}, and it adds each directory that it searches and
   *     each annotation file that it passes to {@code action}
   */
  private static void forEachAnnotationFile(
      File location,
      AnnotationFileType fileType,
      boolean wasFoundBySearch,
      Consumer<AnnotationFileResource> action,
      Consumer<File> skippedAction,
      Set<Path> visitedPaths) {
    if (wasFoundBySearch && isHidden(location.getName())) {
      return;
    }
    if (location.isDirectory()) {
      if (!visitedPaths.add(realPath(location))) {
        return;
      }
      File[] directoryContents = location.listFiles();
      if (directoryContents == null) {
        action.accept(
            unreadableResource(location.getPath(), new IOException("could not list directory")));
        return;
      }
      Arrays.sort(directoryContents, Comparator.comparing(File::getName));
      for (File enclosed : directoryContents) {
        forEachAnnotationFile(enclosed, fileType, true, action, skippedAction, visitedPaths);
      }
    } else if (location.isFile()) {
      String name = location.getName();
      if (isArchive(name)) {
        if (!wasFoundBySearch) {
          // Passes an archive entry while its archive is open, and reads the entry's contents just
          // before passing it, so an archive's entries need not all be in memory at once.
          forEachArchiveEntry(location, fileType, action);
        } else if (mightContainAnnotationFile(location, fileType)) {
          skippedAction.accept(location);
        }
      } else if ((wasFoundBySearch
              ? hasAnnotationFileExtension(name, fileType)
              : isUsableNamedFile(name, fileType))
          && visitedPaths.add(realPath(location))) {
        action.accept(new FileAnnotationFileResource(location));
      }
    }
  }

  /**
   * Returns the real path of the given file: an absolute path with no symbolic links and no {@code
   * .} or {@code ..} components. For example, if {@code /home/user/stubs/loop} is a symbolic link
   * whose target is {@code .}, then its real path is {@code /home/user/stubs}. If the real path
   * cannot be determined, returns the file's absolute path with its {@code .} and {@code ..}
   * components removed.
   *
   * @param file a file or directory
   * @return the real path of {@code file}
   */
  public static Path realPath(File file) {
    Path path = file.toPath();
    try {
      return path.toRealPath();
    } catch (IOException e) {
      return path.toAbsolutePath().normalize();
    }
  }

  /**
   * Opens the given archive, passes each annotation file of type {@code fileType} in it to {@code
   * action}, and closes the archive.
   *
   * @param archive a JAR or ZIP archive
   * @param fileType type of annotation files to pass to {@code action}
   * @param action the operation to perform on each annotation file in {@code archive}
   */
  private static void forEachArchiveEntry(
      File archive, AnnotationFileType fileType, Consumer<AnnotationFileResource> action) {
    JarFile jarFile;
    try {
      jarFile = new JarFile(archive);
    } catch (IOException e) {
      action.accept(unreadableResource(archive.getPath(), e));
      return;
    }
    try (jarFile) {
      Iterator<JarEntry> entries = jarFile.entries().asIterator();
      while (entries.hasNext()) {
        JarEntry entry = entries.next();
        if (isArchiveEntryAnnotationFile(entry.getName(), fileType)) {
          action.accept(archiveEntry(archive, jarFile, entry));
        }
      }
    } catch (IOException e) {
      // Closing an archive that was opened for reading does not lose any data.
    }
  }

  /**
   * Returns true if the given {@link ExecutableElement} is the canonical constructor of a record
   * (i.e., the parameter types of the constructor correspond to the parameter types of the record
   * components, ignoring annotations).
   *
   * @param elt the constructor/method to check
   * @param types the Types instance to use for comparing types
   * @return true if elt is the canonical constructor of the record containing it
   */
  public static boolean isCanonicalConstructor(ExecutableElement elt, Types types) {
    if (elt.getKind() != ElementKind.CONSTRUCTOR) {
      return false;
    }
    TypeElement enclosing = (TypeElement) elt.getEnclosingElement();
    if (enclosing.getKind() != ElementKind.RECORD) {
      return false;
    }
    List<? extends Element> recordComponents = enclosing.getRecordComponents();
    if (recordComponents.size() == elt.getParameters().size()) {
      for (int i = 0; i < recordComponents.size(); i++) {
        if (!types.isSameType(
            recordComponents.get(i).asType(), elt.getParameters().get(i).asType())) {
          return false;
        }
      }
      return true;
    }
    return false;
  }
}
