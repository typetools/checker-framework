package org.checkerframework.framework.stub;

import com.sun.source.tree.CompilationUnitTree;
import io.github.classgraph.ClassGraph;
import java.io.BufferedInputStream;
import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.net.JarURLConnection;
import java.net.URI;
import java.net.URISyntaxException;
import java.net.URL;
import java.net.URLConnection;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.StringJoiner;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import javax.annotation.processing.ProcessingEnvironment;
import javax.lang.model.element.Element;
import javax.lang.model.element.ElementKind;
import javax.lang.model.element.ExecutableElement;
import javax.lang.model.element.TypeElement;
import javax.lang.model.type.TypeMirror;
import javax.lang.model.util.Types;
import javax.tools.Diagnostic;
import org.checkerframework.checker.nullness.qual.Nullable;
import org.checkerframework.checker.signature.qual.CanonicalNameOrEmpty;
import org.checkerframework.common.basetype.BaseTypeChecker;
import org.checkerframework.framework.qual.StubFiles;
import org.checkerframework.framework.source.SourceChecker;
import org.checkerframework.framework.stub.AnnotationFileParser.AnnotationFileAnnotations;
import org.checkerframework.framework.stub.AnnotationFileParser.FakeOverride;
import org.checkerframework.framework.stub.AnnotationFileParser.RecordComponentStub;
import org.checkerframework.framework.stub.AnnotationFileUtil.AnnotationFileType;
import org.checkerframework.framework.type.AnnotatedTypeFactory;
import org.checkerframework.framework.type.AnnotatedTypeMirror;
import org.checkerframework.framework.type.AnnotatedTypeMirror.AnnotatedExecutableType;
import org.checkerframework.javacutil.AnnotationMirrorSet;
import org.checkerframework.javacutil.BugInCF;
import org.checkerframework.javacutil.ElementUtils;
import org.checkerframework.javacutil.SystemUtil;
import org.checkerframework.javacutil.TypesUtils;
import org.plumelib.util.CollectionsP;

/**
 * Holds information about types parsed from annotation files (stub files or ajava files). When
 * using an ajava file, only holds information on public elements as with stub files.
 */
public class AnnotationFileElementTypes {
  /** Annotations from annotation files (but not from annotated JDK files). */
  private final AnnotationFileAnnotations annotationFileAnnos;

  /**
   * True if a file is currently being parsed. (If one is being parsed, don't try to parse another.)
   */
  private boolean parsing;

  /** AnnotatedTypeFactory. */
  private final AnnotatedTypeFactory factory;

  /**
   * Mapping from fully-qualified class name to corresponding JDK stub files from the file system
   * that have not yet been read. When a file is read, its mapping is removed from this map.
   *
   * <p>By contrast, {@link #remainingJdkStubFilesJar} contains JDK stub files from checker.jar.
   */
  private final Map<String, Path> remainingJdkStubFiles = new HashMap<>();

  /**
   * Mapping from fully-qualified class name to corresponding JDK stub files from checker.jar that
   * have not yet been read. When a file is read, its mapping is removed from this map.
   *
   * <p>By contrast, {@link #remainingJdkStubFiles} contains JDK stub files from the file system.
   */
  private final Map<String, String> remainingJdkStubFilesJar = new HashMap<>();

  /** Which version number of the annotated JDK should be used? */
  private final String annotatedJdkVersion;

  /** True if the JDK should be parsed. */
  private final boolean shouldParseJdk;

  /** True if all JDK files should be parsed at startup rather than as needed. */
  private final boolean parseAllJdkFiles;

  /** True if -ApermitMissingJdk was passed on the command line. */
  private final boolean permitMissingJdk;

  /** True if -Aignorejdkastub was passed on the command line. */
  private final boolean ignorejdkastub;

  /** True if -AstubDebug was passed on the command line. */
  private final boolean stubDebug;

  /**
   * Creates an empty annotation source.
   *
   * @param factory a type factory
   */
  public AnnotationFileElementTypes(AnnotatedTypeFactory factory) {
    this.factory = factory;
    this.annotationFileAnnos = new AnnotationFileAnnotations();
    this.parsing = false;
    String release = SystemUtil.getReleaseValue(factory.getProcessingEnv());
    this.annotatedJdkVersion = release != null ? release : String.valueOf(SystemUtil.jreVersion);

    this.shouldParseJdk = !factory.getChecker().hasOption("ignorejdkastub");
    this.parseAllJdkFiles = factory.getChecker().hasOption("parseAllJdk");
    this.permitMissingJdk = factory.getChecker().hasOption("permitMissingJdk");
    this.ignorejdkastub = factory.getChecker().hasOption("ignorejdkastub");
    this.stubDebug = factory.getChecker().hasOption("stubDebug");
  }

  /**
   * Returns true if files are currently being parsed; otherwise, false.
   *
   * @return true if files are currently being parsed; otherwise, false
   */
  public boolean isParsing() {
    return parsing;
  }

  /**
   * Parses the stub files in the following order:
   *
   * <ol>
   *   <li>jdk.astub in this directory, if it exists and ignorejdkastub option is not supplied
   *   <li>jdk.astub in the same directory as the checker, if it exists and ignorejdkastub option is
   *       not supplied
   *   <li>If parsing annotated JDK as stub files, all package-info.java files under the jdk/
   *       directory. (The JDK source code files will be parsed later, on demand.)
   *   <li>Stub files listed in @StubFiles annotation on the checker; must be in same directory as
   *       the checker
   *   <li>Stub files returned by {@link BaseTypeChecker#getExtraStubFiles} (treated like those
   *       listed in @StubFiles annotation)
   *   <li>Stub files provided via {@code -Astubs} compiler option
   *   <li>IntelliJ IDEA external annotations provided via {@code -AintellijAnnotations} compiler
   *       option
   * </ol>
   *
   * <p>If a type is annotated with a qualifier from the same hierarchy in more than one stub file,
   * the qualifier in the last stub file is applied.
   *
   * <p>The JDK stub files are only parsed if a type or declaration annotation is requested from a
   * class in that file.
   */
  public void parseStubFiles() {
    if (stubDebug) {
      System.out.printf(
          "entered parseStubFiles() for %s, ignorejdkastub=%s%n",
          factory.getClass().getSimpleName(), ignorejdkastub);
    }
    parsing = true;
    try {
      BaseTypeChecker checker = factory.getChecker();
      if (!ignorejdkastub) {
        // 1. jdk.astub
        // Only look in .jar files, and parse it right away.
        String jdkVersionStub = "jdk" + annotatedJdkVersion + ".astub";
        parseOneStubFile(this.getClass(), "jdk.astub");
        parseOneStubFile(this.getClass(), jdkVersionStub);
        parseOneStubFile(checker.getClass(), "jdk.astub");
        parseOneStubFile(checker.getClass(), jdkVersionStub);
        // This needs to be special-cased for every jdkX.astub for which files exist. :-(
        if (annotatedJdkVersion.equals("8")) {
          String jdk11Stub = "jdk11.astub";
          parseOneStubFile(this.getClass(), jdk11Stub);
          parseOneStubFile(checker.getClass(), jdk11Stub);
        }

        // 2. Annotated JDK
        // This preps but does not parse the JDK files (except package-info.java files).
        // The JDK source code files will be parsed later, on demand.
        prepJdkStubs();
      }

      // 3. Stub files listed in @StubFiles annotation on the checker
      StubFiles stubFilesAnnotation = checker.getClass().getAnnotation(StubFiles.class);
      if (stubFilesAnnotation != null) {
        parseAnnotationFiles(
            Arrays.asList(stubFilesAnnotation.value()), AnnotationFileType.BUILTIN_STUB);
      }

      // 4. Stub files returned by the `getExtraStubFiles()` method
      parseAnnotationFiles(checker.getExtraStubFiles(), AnnotationFileType.BUILTIN_STUB);

      // 5. Stub files provided via -Astubs command-line option
      String stubsOption = checker.getOption("stubs");
      if (stubsOption != null) {
        parseAnnotationFiles(
            SystemUtil.pathSeparatorSplitter.splitToList(stubsOption),
            AnnotationFileType.COMMAND_LINE_STUB);
      }

      // 6. Annotations provided via -AintellijAnnotations command-line option
      // Do not consider options passed only to a subchecker, such as
      // -ASubchecker_intellijAnnotations=..., which apply only to that subchecker.
      Map<String, String> options = checker.getOptionsNoSubcheckers();
      if (options.containsKey("intellijAnnotations")) {
        // The value is null if the option was given as -AintellijAnnotations, with no "=".
        String intellijAnnotationsOption = options.get("intellijAnnotations");
        List<String> intellijAnnotationPaths =
            intellijAnnotationsOption == null
                ? Collections.emptyList()
                : SystemUtil.pathSeparatorSplitter.splitToList(intellijAnnotationsOption);
        if (intellijAnnotationPaths.isEmpty()) {
          checker.messageOnce(
              Diagnostic.Kind.ERROR,
              "-AintellijAnnotations requires a value: a list of files, directories, or archives,"
                  + " separated by \""
                  + File.pathSeparator
                  + "\"");
        } else {
          parseIntellijAnnotations(intellijAnnotationPaths);
        }
      }
    } finally {
      parsing = false;
    }

    if (stubDebug) {
      System.out.printf("exited parseStubFiles() for %s%n", factory.getClass().getSimpleName());
    }
  }

  /**
   * Parses one .astub file.
   *
   * @param checkerClass the location of the resource in the checker.jar file
   * @param stubFileName the basename of the .astub file
   */
  private void parseOneStubFile(Class<?> checkerClass, String stubFileName) {
    BaseTypeChecker checker = factory.getChecker();
    ProcessingEnvironment processingEnv = factory.getProcessingEnv();
    try (InputStream jdkVersionStubIn = checkerClass.getResourceAsStream(stubFileName)) {
      if (jdkVersionStubIn != null) {
        if (stubDebug) {
          AnnotationFileParser.stubDebugStatic(
              processingEnv,
              "parseOneStubFile(%s, %s): jdkVersionStubIn = %s%n",
              checkerClass.getSimpleName(),
              stubFileName,
              jdkVersionStubIn);
        }
        AnnotationFileParser.parseStubFile(
            checkerClass.getResource(stubFileName).toString(),
            jdkVersionStubIn,
            factory,
            processingEnv,
            annotationFileAnnos,
            AnnotationFileType.BUILTIN_STUB);
      }
    } catch (IOException e) {
      checker.messageOnce(
          Diagnostic.Kind.WARNING,
          "Could not read annotation resource from "
              + checkerClass
              + ": "
              + stubFileName
              + ": "
              + e);
    }
  }

  /** Parses the ajava files passed through the -Aajava command-line option. */
  public void parseAjavaFiles() {
    parsing = true;
    try {
      // TODO: Error if this is called more than once?
      SourceChecker checker = factory.getChecker();
      List<String> ajavaFiles = checker.getStringsOption("ajava", File.pathSeparator);
      parseAnnotationFiles(ajavaFiles, AnnotationFileType.AJAVA);
    } finally {
      parsing = false;
    }
  }

  /**
   * Parses the ajava file {@code ajavaFile} assuming {@code cuTree} represents the compilation unit
   * of that file. Uses {@code cuTree} to get information from javac on specific elements of {@code
   * ajavaFile}, enabling storage of more detailed annotation information than with just the ajava
   * file.
   *
   * @param ajavaFile an ajava file, which may be in the file system or an entry in an archive
   * @param cuTree javac tree for the compilation unit stored in {@code ajavaFile}
   */
  public void parseAjavaFileWithTree(AnnotationFileResource ajavaFile, CompilationUnitTree cuTree) {
    String ajavaPath = ajavaFile.getDescription();
    parsing = true;
    SourceChecker checker = factory.getChecker();
    ProcessingEnvironment processingEnv = factory.getProcessingEnv();
    try (InputStream in = ajavaFile.getInputStream()) {
      if (stubDebug) {
        AnnotationFileParser.stubDebugStatic(
            processingEnv,
            "parseAjavaFileWithTree(%s, %s): checker = %s, in = %s%n",
            ajavaPath,
            System.identityHashCode(cuTree),
            checker.getClass().getSimpleName(),
            in);
      }
      AnnotationFileParser.parseAjavaFile(
          ajavaPath, in, cuTree, factory, processingEnv, annotationFileAnnos);
    } catch (IOException e) {
      checker.messageOnce(
          Diagnostic.Kind.WARNING, "Could not read ajava file: " + ajavaPath + ": " + e);
    } finally {
      parsing = false;
    }
  }

  /**
   * Parses IntelliJ annotation files.
   *
   * @param intellijAnnotationPaths list of files, directories, or jars/zips to parse
   */
  public void parseIntellijAnnotations(List<String> intellijAnnotationPaths) {
    if (intellijAnnotationPaths.isEmpty()) {
      return;
    }
    boolean wasParsing = parsing;
    parsing = true;
    try {
      ProcessingEnvironment processingEnv = factory.getProcessingEnv();
      if (stubDebug) {
        AnnotationFileParser.stubDebugStatic(
            processingEnv, "AFET.parseIntellijAnnotations(%s)", intellijAnnotationPaths);
      }
      SourceChecker checker = factory.getChecker();
      for (String path : intellijAnnotationPaths) {
        File location = AnnotationFileUtil.findFileSystemLocation(path);
        if (location == null) {
          checker.messageOnce(
              Diagnostic.Kind.ERROR, "IntelliJ IDEA annotations file not found: " + path);
          continue;
        }
        // Parse each resource as it is found, so that the contents of all the annotation files
        // in an archive need not be in memory at once.  Count every resource, including
        // unreadable ones, which are reported when they are parsed.
        int[] numResources = {0};
        AnnotationFileUtil.forEachAnnotationFile(
            location,
            AnnotationFileType.INTELLIJ_ANNOTATIONS,
            resource -> {
              numResources[0]++;
              parseIntellijAnnotationResource(resource);
            },
            archive ->
                checker.messageOnce(
                    Diagnostic.Kind.NOTE,
                    "Not reading archive "
                        + archive
                        + ", which is within directory "
                        + path
                        + "; to read it, name the archive itself"));
        if (numResources[0] == 0) {
          // The path exists but contains no annotations.xml file, so the user gets no
          // annotations from it.  That is most likely a mistake, so warn rather than issuing a
          // note, which javac does not display by default.
          checker.messageOnce(
              Diagnostic.Kind.WARNING, "No annotations.xml file found within " + path);
        }
      }
    } finally {
      parsing = wasParsing;
    }
  }

  /**
   * Parses the given IntelliJ IDEA annotation file. Issues an error if it cannot be read.
   *
   * @param resource an IntelliJ IDEA annotation file
   */
  private void parseIntellijAnnotationResource(AnnotationFileResource resource) {
    try (BufferedInputStream annotationFileStream =
        new BufferedInputStream(resource.getInputStream())) {
      IntelliJAnnotationParser.parseAnnotationsXml(
          resource.getDescription(),
          annotationFileStream,
          factory,
          factory.getProcessingEnv(),
          annotationFileAnnos,
          this::maybeParseEnclosingJdkClass);
    } catch (IOException e) {
      factory
          .getChecker()
          .messageOnce(
              Diagnostic.Kind.ERROR,
              "Could not read IntelliJ IDEA annotations: " + resource.getDescription() + ": " + e);
    }
  }

  /**
   * Parses the files in {@code annotationFiles} of the given file type. This includes files listed
   * directly in {@code annotationFiles} and for each listed directory, also includes all files
   * located in that directory (recursively).
   *
   * @param annotationFiles list of files and directories to parse
   * @param fileType the file type of files to parse
   */
  private void parseAnnotationFiles(List<String> annotationFiles, AnnotationFileType fileType) {
    if (annotationFiles.isEmpty()) {
      return;
    }

    SourceChecker checker = factory.getChecker();
    ProcessingEnvironment processingEnv = factory.getProcessingEnv();
    if (stubDebug) {
      AnnotationFileParser.stubDebugStatic(
          processingEnv, "AFET.parseAnnotationFiles(%s, %s)", annotationFiles, fileType);
    }
    // We use parseStubFile here even for ajava files because at this stage ajava files are parsed
    // as stub files. The extra annotation data in an ajava file is parsed when type-checking the
    // ajava file's corresponding Java file.
    AnnotationFileType parseType =
        fileType == AnnotationFileType.AJAVA ? AnnotationFileType.AJAVA_AS_STUB : fileType;
    for (String path : annotationFiles) {
      File location = AnnotationFileUtil.findFileSystemLocation(path);
      if (location != null) {
        if (location.isFile()
            && !AnnotationFileUtil.isArchive(location.getName())
            && !AnnotationFileUtil.isUsableNamedFile(location.getName(), fileType)) {
          warnUnusableNamedFile(path, fileType);
          continue;
        }
        AnnotationFileUtil.forEachAnnotationFile(
            location,
            fileType,
            resource -> parseAnnotationFileResource(resource, parseType),
            archive ->
                checker.messageOnce(
                    Diagnostic.Kind.NOTE,
                    "Not reading archive "
                        + archive
                        + ", which is within directory "
                        + location
                        + "; to read it, name the archive itself"));
      } else {
        // We didn't find the files.
        // If the file has a prefix of "checker.jar/" then look for the file in the top
        // level directory of the jar that contains the checker.
        String namedPath = path;
        if (path.startsWith("checker.jar/")) {
          path = "/" + path.substring("checker.jar/".length());
        }
        URL classpathResource = checker.getClass().getResource(path);
        if (classpathResource != null) {
          // A classpath resource is read as a single annotation file (never as an archive), so it
          // is subject to the same naming rule as a file on disk.
          if (!AnnotationFileUtil.isUsableNamedFile(path, fileType)) {
            warnUnusableNamedFile(namedPath, fileType);
            continue;
          }
          parseAnnotationFileResource(urlResource(path, classpathResource), parseType);
        } else {
          // Didn't find the file.  Issue a warning.

          // When using a compound checker, the target file may be found by the
          // current checker's parent checkers. Also check this to avoid a false
          // warning. Currently, only the original checker will try to parse the
          // target file, the parent checkers are only used to reduce false
          // warnings.
          SourceChecker currentChecker = checker;
          boolean findByParentCheckers = false;
          while (currentChecker != null) {
            URL topLevelResource = currentChecker.getClass().getResource("/" + path);
            if (topLevelResource != null) {
              currentChecker.message(
                  Diagnostic.Kind.WARNING,
                  path
                      + " should be in the same directory as "
                      + currentChecker.getClass().getSimpleName()
                      + ".class, but is at the top level of a jar file: "
                      + topLevelResource);
              findByParentCheckers = true;
              break;
            } else {
              currentChecker = currentChecker.getParentChecker();
            }
          }
          // If there exists one parent checker that can find this file, don't report
          // a warning.
          if (!findByParentCheckers) {
            File parentPath = new File(path).getParentFile();
            String parentPathDescription =
                (parentPath == null
                    ? "current directory"
                    : "directory " + parentPath.getAbsolutePath());
            String testSrc = System.getProperty("test.src");
            String msg =
                checker.getClass().getSimpleName()
                    + " did not find annotation file or directory "
                    + path
                    + " on classpath or within "
                    + parentPathDescription
                    + ((testSrc == null || new File(path).isAbsolute())
                        ? ""
                        : (" or within directory " + testSrc));
            StringJoiner sj = new StringJoiner(System.lineSeparator() + "  ");
            sj.add(msg);
            sj.add("Classpath:");
            for (URI uri : new ClassGraph().getClasspathURIs()) {
              sj.add(uri.toString());
            }
            checker.message(Diagnostic.Kind.WARNING, sj.toString());
          }
        }
      }
    }
  }

  /**
   * Returns an annotation file resource whose contents are read from the given URL.
   *
   * @param description a description of the resource, such as the path that was used to find it;
   *     used for diagnostics
   * @param url a URL, such as the one that {@link Class#getResource} returns
   * @return an annotation file resource whose contents are read from {@code url}
   */
  private static AnnotationFileResource urlResource(String description, URL url) {
    return new AnnotationFileResource() {
      @Override
      public String getDescription() {
        return description;
      }

      @Override
      public InputStream getInputStream() throws IOException {
        URLConnection connection = url.openConnection();
        // Without this, a "jar:" URL reads from a JarFile that the JDK caches and never closes,
        // so the jar stays open (and, on Windows, locked) after the compilation ends.
        connection.setUseCaches(false);
        return connection.getInputStream();
      }
    };
  }

  /**
   * Parses the given annotation file as a stub file and adds its annotations to {@link
   * #annotationFileAnnos}. Issues a warning if the file cannot be read. Does nothing if the file
   * consists only of whitespace, as {@link #isStubWhitespace} defines it.
   *
   * @param resource an annotation file
   * @param parseType the file type to parse {@code resource} as; a stub file type
   */
  private void parseAnnotationFileResource(
      AnnotationFileResource resource, AnnotationFileType parseType) {
    // Read the entire file, so that a read failure is reported below as an IOException and so
    // that the whole file can be checked for being whitespace-only.
    byte[] contents;
    try (InputStream in = resource.getInputStream()) {
      contents = in.readAllBytes();
    } catch (IOException e) {
      factory
          .getChecker()
          .messageOnce(
              Diagnostic.Kind.WARNING,
              "Could not read annotation resource: " + resource.getDescription() + ": " + e);
      return;
    }
    // Is it necessary to also skip files that consist only of Java comments?
    if (isBlank(contents)) {
      return;
    }
    AnnotationFileParser.parseStubFile(
        resource.getDescription(),
        new ByteArrayInputStream(contents),
        factory,
        factory.getProcessingEnv(),
        annotationFileAnnos,
        parseType);
  }

  /**
   * Issues a warning that a file that the user named is being ignored, because its name does not
   * suit its file type, as {@link AnnotationFileUtil#isUsableNamedFile} determines.
   *
   * @param path a file name, as the user supplied it
   * @param fileType the type of annotation file that the user supplied {@code path} as
   */
  private void warnUnusableNamedFile(String path, AnnotationFileType fileType) {
    String reason;
    if (fileType == AnnotationFileType.COMMAND_LINE_STUB) {
      reason = ", which is an ajava file; supply it via -Aajava";
    } else if (fileType.isStub()) {
      reason = ": the name of a stub file must not end with .ajava";
    } else if (path.endsWith(".astub")) {
      reason = ", which is a stub file; supply it via -Astubs";
    } else {
      reason = ": the name of an ajava file must end with .ajava";
    }
    factory.getChecker().messageOnce(Diagnostic.Kind.WARNING, "Ignoring " + path + reason);
  }

  /**
   * Returns true if the given UTF-8 text consists only of whitespace, as {@link #isStubWhitespace}
   * defines it.
   *
   * @param contents UTF-8 text
   * @return true if {@code contents} consists only of whitespace
   */
  private static boolean isBlank(byte[] contents) {
    for (int i = 0; i < contents.length; i++) {
      byte b = contents[i];
      if (b < 0) {
        // A non-ASCII character, which might be whitespace. Decode only the rest of the text.
        return new String(contents, i, contents.length - i, StandardCharsets.UTF_8)
            .codePoints()
            .allMatch(AnnotationFileElementTypes::isStubWhitespace);
      }
      if (!isStubWhitespace(b)) {
        return false;
      }
    }
    return true;
  }

  /**
   * Returns true if the stub file parser treats the given character as whitespace. Those characters
   * are the ASCII characters that are whitespace in Java (space, tab, form feed, and the line
   * terminators CR and LF) and the non-ASCII characters that {@link Character#isWhitespace}
   * accepts, such as U+2003 (em space).
   *
   * @param c a Unicode code point
   * @return true if the stub file parser treats {@code c} as whitespace
   */
  private static boolean isStubWhitespace(int c) {
    if (c > 0x7F) {
      return Character.isWhitespace(c);
    }
    return c == ' ' || c == '\t' || c == '\f' || c == '\r' || c == '\n';
  }

  /**
   * Returns the annotated type for {@code e} containing only annotations explicitly written in an
   * annotation file. Returns {@code null} if {@code e} does not appear in an annotation file.
   *
   * @param e an Element whose type is returned
   * @return an AnnotatedTypeMirror for {@code e} containing only annotations explicitly written in
   *     the annotation file and in the element. Returns {@code null} if {@code e} does not appear
   *     in an annotation file.
   */
  public @Nullable AnnotatedTypeMirror getAnnotatedTypeMirror(Element e) {
    if (isParsing()) {
      return null;
    }
    maybeParseEnclosingJdkClass(e);
    AnnotatedTypeMirror type = annotationFileAnnos.atypes.get(e);
    return type == null ? null : type.deepCopy();
  }

  /**
   * Returns the set of declaration annotations for {@code elt} containing only annotations
   * explicitly written in an annotation file, or the empty set if {@code elt} does not appear in an
   * annotation file.
   *
   * @param elt element for which annotations are returned
   * @return the declaration annotations for {@code elt} containing only annotations explicitly
   *     written in the annotation file, or the empty set if {@code elt} does not appear in an
   *     annotation file
   */
  public @Nullable AnnotationMirrorSet getDeclAnnotations(Element elt) {
    if (stubDebug) {
      if (isParsing()) {
        System.out.printf(
            "AFET.getDeclAnnotations(%s [%s]): isParsing() => true, returning emptySet.%n",
            elt, elt.getClass());
      } else {
        System.out.printf(
            "AFET.getDeclAnnotations(%s [%s]): isParsing() => false, proceeding.%n",
            elt, elt.getClass());
      }
    }

    if (isParsing()) {
      return AnnotationMirrorSet.emptySet();
    }

    maybeParseEnclosingJdkClass(elt);
    String eltName = ElementUtils.getQualifiedName(elt);
    if (annotationFileAnnos.declAnnos.containsKey(eltName)) {
      return annotationFileAnnos.declAnnos.get(eltName);
    } else {
      // Handle annotations on record declarations.
      boolean canTransferAnnotationsToSameName;
      // Do nothing unless this element is a record.
      Element enclosingType =
          switch (elt.getKind()) {
            case METHOD -> {
              // Annotations transfer to zero-arg accessor methods of same name:
              canTransferAnnotationsToSameName =
                  ((ExecutableElement) elt).getParameters().isEmpty();
              yield elt.getEnclosingElement();
            }
            case FIELD -> {
              // Annotations transfer to fields of same name:
              canTransferAnnotationsToSameName = true;
              yield elt.getEnclosingElement();
            }
            case PARAMETER -> {
              // Annotations transfer to compact canonical constructor parameter of same name:
              canTransferAnnotationsToSameName =
                  ElementUtils.isCompactCanonicalRecordConstructor(elt.getEnclosingElement())
                      && elt.getEnclosingElement().getKind() == ElementKind.CONSTRUCTOR;
              yield elt.getEnclosingElement().getEnclosingElement();
            }
            default -> {
              canTransferAnnotationsToSameName = false;
              yield null;
            }
          };

      if (canTransferAnnotationsToSameName
          && enclosingType != null
          && enclosingType.getKind() == ElementKind.RECORD) {
        AnnotationFileParser.RecordStub recordStub =
            annotationFileAnnos.records.get(ElementUtils.getQualifiedName(enclosingType));
        if (recordStub != null
            && recordStub.componentsByName.containsKey(elt.getSimpleName().toString())) {
          RecordComponentStub recordComponentStub =
              recordStub.componentsByName.get(elt.getSimpleName().toString());
          return recordComponentStub.getAnnotationsForTarget(elt.getKind());
        }
      }
    }
    return AnnotationMirrorSet.emptySet();
  }

  /**
   * Adds annotations from stub files for the corresponding record components (if the given
   * constructor/method is the canonical constructor or a record accessor). Such transfer is
   * automatically done by javac usually, but not from stubs.
   *
   * @param types a Types instance used for checking type equivalence
   * @param elt a member. This method does nothing if it's not a method or constructor.
   * @param memberType the type corresponding to the element elt; side-effected by this method
   */
  public void injectRecordComponentType(
      Types types, Element elt, AnnotatedExecutableType memberType) {
    if (isParsing()) {
      throw new BugInCF("parsing while calling injectRecordComponentType");
    }

    if (elt.getKind() == ElementKind.METHOD) {
      if (((ExecutableElement) elt).getParameters().isEmpty()) {
        String recordName = ElementUtils.getQualifiedName(elt.getEnclosingElement());
        AnnotationFileParser.RecordStub recordComponentType =
            annotationFileAnnos.records.get(recordName);
        if (recordComponentType != null) {
          // If the record component has an annotation in the stub, the component
          // annotation replaces any from the same hierarchy on the accessor method,
          // unless there is an accessor in the stubs file (which may or may not have an
          // annotation in the same hierarchy; the user may want to specify the annotation
          // or deliberately not annotate the accessor).
          // We thus only replace the method annotation with the component annotation
          // if there is no accessor in the stubs file:
          RecordComponentStub recordComponentStub =
              recordComponentType.componentsByName.get(elt.getSimpleName().toString());
          if (recordComponentStub != null && !recordComponentStub.hasAccessorInStubs()) {
            memberType
                .getReturnType()
                .replaceAnnotations(recordComponentStub.type.getPrimaryAnnotations());
          }
        }
      }
    } else if (elt.getKind() == ElementKind.CONSTRUCTOR) {
      if (AnnotationFileUtil.isCanonicalConstructor((ExecutableElement) elt, types)) {
        TypeElement enclosing = (TypeElement) elt.getEnclosingElement();
        AnnotationFileParser.RecordStub recordComponentType =
            annotationFileAnnos.records.get(enclosing.getQualifiedName().toString());
        if (recordComponentType != null) {
          List<AnnotatedTypeMirror> componentsInCanonicalConstructor =
              recordComponentType.getComponentsInCanonicalConstructor();
          if (componentsInCanonicalConstructor != null) {
            for (int i = 0; i < componentsInCanonicalConstructor.size(); i++) {
              memberType
                  .getParameterTypes()
                  .get(i)
                  .replaceAnnotations(
                      componentsInCanonicalConstructor.get(i).getPrimaryAnnotations());
            }
          }
        }
      }
    }
  }

  /**
   * Returns the method type of the most specific fake override for the given element, when used as
   * a member of the given type.
   *
   * @param elt element for which annotations are returned
   * @param receiverType the type of the class that contains member (or a subtype of it)
   * @return the most specific AnnotatedTypeMirror for {@code elt} that is a fake override, or null
   *     if there are no fake overrides
   */
  public @Nullable AnnotatedExecutableType getFakeOverride(
      Element elt, AnnotatedTypeMirror receiverType) {
    if (isParsing()) {
      throw new BugInCF("parsing while calling getFakeOverride");
    }

    if (elt.getKind() != ElementKind.METHOD) {
      return null;
    }

    ExecutableElement method = (ExecutableElement) elt;

    // The method type of each fake override is currently always an AnnotatedExecutableType.
    List<FakeOverride> candidates = annotationFileAnnos.fakeOverrides.get(method);

    if (candidates == null || candidates.isEmpty()) {
      return null;
    }

    TypeMirror receiverTypeMirror = receiverType.getUnderlyingType();

    // A list of fake receiver types.
    List<TypeMirror> applicableClasses = new ArrayList<>();
    List<TypeMirror> applicableInterfaces = new ArrayList<>();
    for (FakeOverride fakeOverride : candidates) {
      TypeMirror fakeLocation = fakeOverride.location();
      AnnotatedExecutableType candidate = (AnnotatedExecutableType) fakeOverride.methodType();
      if (factory.types.isSameType(receiverTypeMirror, fakeLocation)) {
        return candidate;
      } else if (factory.types.isSubtype(receiverTypeMirror, fakeLocation)) {
        TypeElement fakeElement = TypesUtils.getTypeElement(fakeLocation);
        switch (fakeElement.getKind()) {
          case CLASS, ENUM -> applicableClasses.add(fakeLocation);
          case INTERFACE, ANNOTATION_TYPE -> applicableInterfaces.add(fakeLocation);
          default ->
              throw new BugInCF(
                  "What type? %s %s %s",
                  fakeElement.getKind(), fakeElement.getClass(), fakeElement);
        }
      }
    }

    if (applicableClasses.isEmpty() && applicableInterfaces.isEmpty()) {
      return null;
    }
    TypeMirror fakeReceiverType =
        TypesUtils.mostSpecific(
            !applicableClasses.isEmpty() ? applicableClasses : applicableInterfaces,
            factory.getProcessingEnv());
    if (fakeReceiverType == null) {
      StringJoiner message = new StringJoiner(System.lineSeparator());
      message.add(
          String.format(
              "No most specific fake override found for %s with receiver %s."
                  + " These fake overrides are applicable:",
              elt, receiverTypeMirror));
      for (TypeMirror candidate : applicableClasses) {
        message.add("  class candidate: " + candidate);
      }
      for (TypeMirror candidate : applicableInterfaces) {
        message.add("  interface candidate: " + candidate);
      }
      throw new BugInCF(message.toString());
    }

    for (FakeOverride fakeOverride : candidates) {
      TypeMirror candidateReceiverType = fakeOverride.location();
      if (factory.types.isSameType(fakeReceiverType, candidateReceiverType)) {
        return (AnnotatedExecutableType) fakeOverride.methodType();
      }
    }

    throw new BugInCF(
        "No match for %s in %s %s %s",
        fakeReceiverType, candidates, applicableClasses, applicableInterfaces);
  }

  //
  // End of public methods, private helper methods follow
  //

  /**
   * Parses the outermost enclosing class of {@code e} if it is in the annotated JDK and it has not
   * already been parsed.
   *
   * @param e element whose outermost enclosing class might be parsed, if it is in the JDK and has
   *     not already been parsed
   */
  private void maybeParseEnclosingJdkClass(Element e) {
    if (stubDebug) {
      System.out.printf(
          "maybeParseEnclosingJdkClass(%s encloses %s), shouldParseJdk=%s%n",
          getOutermostEnclosingClass(e), e, shouldParseJdk);
    }
    if (!shouldParseJdk) {
      return;
    }
    String className = getOutermostEnclosingClass(e);
    // `className` can be null if `e` is a package or module element.
    if (className == null || className.isEmpty()) {
      return;
    }
    if (remainingJdkStubFiles.containsKey(className)) {
      parseJdkStubFile(remainingJdkStubFiles.remove(className));
    } else if (remainingJdkStubFilesJar.containsKey(className)) {
      parseJdkJarEntry(remainingJdkStubFilesJar.remove(className));
    } else {
      if (stubDebug) {
        System.out.printf("  not in remaining JDK stub files: %s%n", className);
      }
    }
  }

  /**
   * Returns the fully qualified name of the outermost enclosing class of {@code e} or {@code null}
   * if no such class exists for {@code e}, such as when {@code e} is a package or module element.
   *
   * @param e an element whose outermost enclosing class to return
   * @return the canonical name of the outermost enclosing class of {@code e} or {@code null} if no
   *     class encloses {@code e}
   */
  private @Nullable @CanonicalNameOrEmpty String getOutermostEnclosingClass(Element e) {
    TypeElement enclosingClass = ElementUtils.enclosingTypeElement(e);
    if (enclosingClass == null) {
      return null;
    }
    while (true) {
      Element element = enclosingClass.getEnclosingElement();
      if (element == null || element.getKind() == ElementKind.PACKAGE) {
        break;
      }
      TypeElement t = ElementUtils.enclosingTypeElement(element);
      if (t == null) {
        break;
      }
      enclosingClass = t;
    }
    @SuppressWarnings("signature:assignment" // https://tinyurl.com/cfissue/658:
    // Name.toString should be @PolySignature
    )
    @CanonicalNameOrEmpty String result = enclosingClass.getQualifiedName().toString();
    return result;
  }

  /**
   * Parses the stub file in {@code path}.
   *
   * @param path path to file to parse
   */
  private void parseJdkStubFile(Path path) {
    // This method can be called while an IntelliJ IDEA annotation file is being parsed.
    boolean wasParsing = parsing;
    parsing = true;
    try (InputStream jdkStub = Files.newInputStream(path)) {
      AnnotationFileParser.parseJdkFileAsStub(
          path.toFile().getName(),
          jdkStub,
          factory,
          factory.getProcessingEnv(),
          annotationFileAnnos);
    } catch (IOException e) {
      throw new BugInCF("cannot open the jdk stub file " + path, e);
    } finally {
      parsing = wasParsing;
    }
  }

  /**
   * Parses the stub file in the given jar entry.
   *
   * @param jarEntryName name of the jar entry to parse
   */
  private void parseJdkJarEntry(String jarEntryName) {
    if (stubDebug) {
      System.out.printf("entered parseJdkJarEntry(%s)%n", jarEntryName);
    }

    JarURLConnection connection = getJarURLConnectionToJdk();
    // This method can be called while an IntelliJ IDEA annotation file is being parsed.
    boolean wasParsing = parsing;
    parsing = true;
    try (JarFile jarFile = connection.getJarFile()) {
      try (InputStream jdkStub = jarFile.getInputStream(jarFile.getJarEntry(jarEntryName))) {
        AnnotationFileParser.parseJdkFileAsStub(
            jarEntryName, jdkStub, factory, factory.getProcessingEnv(), annotationFileAnnos);
      } catch (IOException e) {
        throw new BugInCF("cannot open the jdk stub file " + jarEntryName, e);
      }
    } catch (IOException e) {
      throw new BugInCF("cannot open the Jar file " + connection.getEntryName(), e);
    } catch (BugInCF e) {
      throw new BugInCF("Exception while parsing " + jarEntryName + ": " + e.getMessage(), e);
    } finally {
      parsing = wasParsing;
    }

    if (stubDebug) {
      System.out.printf("exited parseJdkJarEntry(%s)%n", jarEntryName);
    }
  }

  /**
   * Returns a JarURLConnection to "/annotated-jdk".
   *
   * @return a JarURLConnection to "/annotated-jdk"
   */
  private JarURLConnection getJarURLConnectionToJdk() {
    URL resourceURL = factory.getClass().getResource("/annotated-jdk");
    JarURLConnection connection;
    try {
      connection = (JarURLConnection) resourceURL.openConnection();

      // disable caching / connection sharing of the low level URLConnection to the Jarfile
      connection.setDefaultUseCaches(false);
      connection.setUseCaches(false);

      connection.connect();
    } catch (IOException e) {
      throw new BugInCF("cannot open a connection to the Jar file " + resourceURL.getFile(), e);
    }
    return connection;
  }

  /**
   * Walks through the JDK directory and creates a mapping, {@link #remainingJdkStubFiles}, from
   * file name to the class contained within it. Also, parses all {@code package-info.java} files.
   */
  private void prepJdkStubs() {
    if (!shouldParseJdk) {
      return;
    }
    URL resourceURL = factory.getClass().getResource("/annotated-jdk");
    if (resourceURL == null) {
      if (permitMissingJdk
          // temporary, for backward compatibility
          || factory.getChecker().hasOption("nocheckjdk")) {
        return;
      }
      throw new BugInCF("JDK not found");
    } else if (resourceURL.getProtocol().contentEquals("jar")) {
      prepJdkFromJar(resourceURL);
    } else if (resourceURL.getProtocol().contentEquals("file")) {
      prepJdkFromFile(resourceURL);
    } else {
      if (permitMissingJdk
          // temporary, for backward compatibility
          || factory.getChecker().hasOption("nocheckjdk")) {
        return;
      }
      throw new BugInCF("JDK not found");
    }
  }

  /**
   * Walks through the JDK directory and creates a mapping, {@link #remainingJdkStubFiles}, from
   * file name to the class contained within it. Also, parses all {@code package-info.java} files.
   *
   * @param jdkDirectory the URL pointing to the JDK directory
   */
  private void prepJdkFromFile(URL jdkDirectory) {
    Path root;
    try {
      root = Paths.get(jdkDirectory.toURI());
    } catch (URISyntaxException e) {
      throw new BugInCF("Cannot parse URL: " + jdkDirectory.toString(), e);
    }

    try (Stream<Path> walk = Files.walk(root)) {
      List<Path> paths =
          walk.filter(p -> Files.isRegularFile(p) && p.toString().endsWith(".java"))
              .sorted()
              .collect(Collectors.toList());
      for (Path path : paths) {
        if (path.endsWith("package-info.java")) {
          parseJdkStubFile(path);
          continue;
        }
        if (path.endsWith("module-info.java")) {
          // JavaParser can't parse module-info files, so skip them.
          continue;
        }
        if (parseAllJdkFiles) {
          parseJdkStubFile(path);
          continue;
        }
        Path relativePath = root.relativize(path);
        // The number 4 is to strip off "/src/<module>/share/classes".
        Path savepath = relativePath.subpath(4, relativePath.getNameCount());
        String savepathString = savepath.toString();
        // The number 5 is to remove trailing ".java".
        String savepathWithoutExtension = savepathString.substring(0, savepathString.length() - 5);
        String fqName = savepathWithoutExtension.replace(File.separatorChar, '.');
        remainingJdkStubFiles.put(fqName, path);
      }
      if (stubDebug) {
        System.out.printf(
            "Contents of remainingJdkStubFiles for %s from %s:%n",
            factory.getClass().getSimpleName(), jdkDirectory);
        printSortedIndented(remainingJdkStubFiles.keySet());
        System.out.printf(
            "End of remainingJdkStubFiles for %s from %s.%n",
            factory.getClass().getSimpleName(), jdkDirectory);
      }
    } catch (IOException e) {
      throw new BugInCF("prepJdkFromFile(" + jdkDirectory + ")", e);
    }
  }

  /**
   * Walks through the JDK directory and creates a mapping, {@link #remainingJdkStubFilesJar}, from
   * file name to the class contained within it. Also, parses all {@code package-info.java} files.
   *
   * @param jdkJarfile the URL pointing to the JDK jarfile
   */
  private void prepJdkFromJar(@SuppressWarnings("UnusedVariable") URL jdkJarfile) {
    JarURLConnection connection = getJarURLConnectionToJdk();

    try (JarFile jarFile = connection.getJarFile()) {
      ArrayList<JarEntry> entries = CollectionsP.makeArrayList(jarFile.entries());
      entries.sort(Comparator.comparing(Object::toString));
      for (JarEntry jarEntry : entries) {
        // filter out directories and non-Java files
        if (jarEntry.isDirectory()) {
          continue;
        }
        String jarEntryName = jarEntry.getName();
        if (!(jarEntryName.startsWith("annotated-jdk") && jarEntryName.endsWith(".java"))
            // JavaParser can't parse module-info files, so skip them.
            || jarEntryName.endsWith("module-info.java")) {
          continue;
        }
        if (parseAllJdkFiles || jarEntryName.endsWith("package-info.java")) {
          parseJdkJarEntry(jarEntryName);
          continue;
        }
        int index = jarEntryName.indexOf("/share/classes/") + "/share/classes/".length();
        // "-5" is to remove ".java" from end of file name
        String fqClassName =
            jarEntryName.substring(index, jarEntryName.length() - 5).replace('/', '.');
        remainingJdkStubFilesJar.put(fqClassName, jarEntryName);
      }
      if (stubDebug) {
        String factoryClass = factory.getClass().getSimpleName().toString();
        String jarFileURL = connection.getJarFileURL().toString();
        System.out.printf(
            "Contents of remainingJdkStubFilesJar for %s from %s:%n", factoryClass, jarFileURL);
        printSortedIndented(remainingJdkStubFilesJar.keySet());
        System.out.printf(
            "End of remainingJdkStubFilesJar for %s from %s.%n", factoryClass, jarFileURL);

        System.out.printf("Contents of %s:%n", jarFileURL);
        printSortedIndented(entries.stream().map(JarEntry::getName).collect(Collectors.toList()));
        System.out.printf("End of %s.%n", jarFileURL);
      }
    } catch (IOException e) {
      throw new BugInCF("Cannot open the jar file " + connection.getJarFileURL(), e);
    }
  }

  /**
   * Prints the strings, in order, each on its own line, indented by two spaces.
   *
   * @param strings a collection of strings
   */
  private void printSortedIndented(Collection<String> strings) {
    List<String> stringList = new ArrayList<>(strings);
    stringList.sort(String::compareTo);
    for (String s : stringList) {
      System.out.printf("  %s%n", s);
    }
  }
}
