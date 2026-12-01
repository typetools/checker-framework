package org.checkerframework.common.wholeprograminference;

import com.sun.source.tree.ClassTree;
import com.sun.source.tree.CompilationUnitTree;
import com.sun.source.tree.MethodTree;
import com.sun.source.tree.VariableTree;
import com.sun.source.util.JavacTask;
import com.sun.source.util.TreePath;
import com.sun.source.util.TreePathScanner;
import com.sun.source.util.Trees;
import com.sun.tools.javac.processing.JavacProcessingEnvironment;
import com.sun.tools.javac.util.Context;
import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import javax.annotation.processing.ProcessingEnvironment;
import javax.lang.model.element.AnnotationMirror;
import javax.lang.model.element.Element;
import javax.lang.model.element.ElementKind;
import javax.lang.model.element.ExecutableElement;
import javax.lang.model.element.TypeElement;
import javax.lang.model.element.VariableElement;
import javax.lang.model.type.TypeMirror;
import javax.tools.Diagnostic;
import javax.tools.DiagnosticCollector;
import javax.tools.JavaCompiler;
import javax.tools.JavaFileObject;
import javax.tools.SimpleJavaFileObject;
import javax.tools.ToolProvider;
import org.checkerframework.common.basetype.BaseTypeChecker;
import org.checkerframework.common.value.ValueChecker;
import org.checkerframework.common.value.qual.MinLen;
import org.checkerframework.common.value.qual.StringVal;
import org.checkerframework.common.wholeprograminference.WholeProgramInference.OutputFormat;
import org.checkerframework.framework.testchecker.nontopdefault.NTDChecker;
import org.checkerframework.framework.testchecker.nontopdefault.qual.NTDMiddle;
import org.checkerframework.framework.testchecker.nontopdefault.qual.NTDSide;
import org.checkerframework.framework.type.AnnotatedTypeFactory;
import org.checkerframework.framework.type.AnnotatedTypeMirror;
import org.checkerframework.javacutil.AnnotationBuilder;
import org.checkerframework.javacutil.AnnotationUtils;
import org.junit.Assert;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

/** Tests for {@link WholeProgramInferenceScenesStorage}. */
public class WholeProgramInferenceScenesStorageTest {

  /** The compilation unit whose elements the tests use. */
  private static final String SOURCE =
      String.join(
          System.lineSeparator(),
          "package testpkg;",
          "@Deprecated",
          "public class Outer {",
          "  int aField;",
          "  String aStringField;",
          "  Outer(int ctorParam) {",
          "    int ctorLocal = ctorParam;",
          "  }",
          "  void aMethod(int methodParam) {",
          "    int methodLocal = methodParam;",
          "  }",
          "  String aliasedMethod() {",
          "    return \"x\";",
          "  }",
          "  String unaliasedMethod() {",
          "    return \"x\";",
          "  }",
          "  <T> void genericMethod(T typeVarParam, Object objectParam) {}",
          "  static class Inner {",
          "    void innerMethod() {",
          "      int innerLocal = 0;",
          "    }",
          "  }",
          "  enum AnEnum {",
          "    CONST;",
          "  }",
          "}");

  /** Maps the name of each declaration in {@link #SOURCE} to its element. */
  private static final Map<String, Element> elements = elementsOf(SOURCE);

  /**
   * A checker, needed to construct a {@link WholeProgramInferenceScenesStorage} and to write out
   * its results. Writing a Scene that contains a method consults {@code checker.getTypeFactory()},
   * to compute the method's contracts, so the checker must be initialized rather than merely
   * constructed. {@code ValueChecker} is a concrete checker that the framework tests already depend
   * on; any other concrete checker would do.
   */
  private static final ValueChecker checker = new ValueChecker();

  /** The type factory of {@link #checker}. */
  private static final AnnotatedTypeFactory typeFactory;

  /**
   * A second checker, whose default qualifier {@code @NTDMiddle} is visible. The default qualifier
   * of {@link #checker}, {@code @UnknownVal}, is invisible, so whole-program inference never writes
   * it, whether or not it is redundant.
   */
  private static final NTDChecker ntdChecker = new NTDChecker();

  /** The type factory of {@link #ntdChecker}. */
  private static final AnnotatedTypeFactory ntdTypeFactory;

  static {
    Context context = new Context();
    ProcessingEnvironment env = JavacProcessingEnvironment.instance(context);
    com.sun.tools.javac.main.JavaCompiler javac =
        com.sun.tools.javac.main.JavaCompiler.instance(context);
    // The list of modules must be initialized before entering symbols.
    javac.initModules(com.sun.tools.javac.util.List.nil());
    javac.enterDone();

    checker.init(env);
    checker.initChecker();
    typeFactory = checker.getTypeFactory();

    ntdChecker.init(env);
    ntdChecker.initChecker();
    ntdTypeFactory = ntdChecker.getTypeFactory();
  }

  /** The directory that whole-program inference writes its results into. */
  @Rule public TemporaryFolder outputDirectory = new TemporaryFolder();

  @Test
  public void classes() {
    assertEnclosingClassName("testpkg.Outer", "Outer", ElementKind.CLASS);
    assertEnclosingClassName("testpkg.Outer$Inner", "Inner", ElementKind.CLASS);
  }

  @Test
  public void methodsAndConstructors() {
    assertEnclosingClassName("testpkg.Outer", "Outer.<init>", ElementKind.CONSTRUCTOR);
    assertEnclosingClassName("testpkg.Outer$Inner", "Inner.<init>", ElementKind.CONSTRUCTOR);
    assertEnclosingClassName("testpkg.Outer", "aMethod", ElementKind.METHOD);
    assertEnclosingClassName("testpkg.Outer$Inner", "innerMethod", ElementKind.METHOD);
  }

  @Test
  public void fieldsAndParameters() {
    assertEnclosingClassName("testpkg.Outer", "aField", ElementKind.FIELD);
    assertEnclosingClassName("testpkg.Outer$AnEnum", "CONST", ElementKind.ENUM_CONSTANT);
    assertEnclosingClassName("testpkg.Outer", "ctorParam", ElementKind.PARAMETER);
    assertEnclosingClassName("testpkg.Outer", "methodParam", ElementKind.PARAMETER);
  }

  @Test
  public void localVariables() {
    assertEnclosingClassName("testpkg.Outer", "ctorLocal", ElementKind.LOCAL_VARIABLE);
    assertEnclosingClassName("testpkg.Outer", "methodLocal", ElementKind.LOCAL_VARIABLE);
    assertEnclosingClassName("testpkg.Outer$Inner", "innerLocal", ElementKind.LOCAL_VARIABLE);
  }

  /**
   * Returns the type of the declaration in {@link #SOURCE} whose name is {@code elementName}.
   *
   * @param elementName the name of a declaration in {@link #SOURCE}
   * @return the type of that declaration
   */
  private TypeMirror typeOf(String elementName) {
    Element element = elements.get(elementName);
    Assert.assertNotNull("no element named " + elementName, element);
    return element.asType();
  }

  /**
   * A file is written out only if a Scene was created for it. {@code setFileModified} enforces that
   * invariant, on which {@code writeResultsToFile} depends.
   */
  @Test
  public void setFileModifiedForFileWithoutScene() {
    WholeProgramInferenceScenesStorage storage = newStorage();
    storage.setFileModified(outputDirectoryPath().resolve("testpkg.Unknown.jaif").toString());
    storage.writeResultsToFile(OutputFormat.JAIF, checker);
    Assert.assertArrayEquals(
        "wrote a file for a class with no Scene", new String[0], outputDirectory.getRoot().list());
  }

  /** A file is written out if a Scene was created for it and it was marked as modified. */
  @Test
  public void setFileModifiedForFileWithScene() {
    WholeProgramInferenceScenesStorage storage = newStorage();
    TypeElement outer = (TypeElement) elements.get("Outer");
    Assert.assertNotNull("no element named Outer", outer);
    Assert.assertTrue(
        "did not add @Deprecated to the Scene for testpkg.Outer",
        storage.addClassDeclarationAnnotation(outer, deprecatedAnnotation(outer)));
    storage.setFileModified(storage.getFileForElement(outer));
    storage.writeResultsToFile(OutputFormat.JAIF, checker);
    Assert.assertArrayEquals(
        "did not write the .jaif file for testpkg.Outer",
        new String[] {"testpkg.Outer.jaif"},
        outputDirectory.getRoot().list());
  }

  /**
   * Writing out a Scene that contains a method consults the checker's type factory, to compute the
   * method's contracts.
   */
  @Test
  public void writeSceneContainingMethod() throws IOException {
    WholeProgramInferenceScenesStorage storage = newStorage();
    ExecutableElement aMethod = (ExecutableElement) elements.get("aMethod");
    TypeElement outer = (TypeElement) elements.get("Outer");
    Assert.assertNotNull("no element named aMethod", aMethod);
    Assert.assertNotNull("no element named Outer", outer);
    Assert.assertTrue(
        "did not add @Deprecated to the Scene for aMethod",
        storage.addMethodDeclarationAnnotation(aMethod, deprecatedAnnotation(outer)));
    storage.setFileModified(storage.getFileForElement(aMethod));
    storage.writeResultsToFile(OutputFormat.JAIF, checker);
    Path jaifFile = outputDirectoryPath().resolve("testpkg.Outer.jaif");
    Assert.assertTrue("did not write " + jaifFile, Files.exists(jaifFile));
    String jaifContents = new String(Files.readAllBytes(jaifFile), StandardCharsets.UTF_8);
    Assert.assertTrue(
        "@Deprecated is not on aMethod in "
            + jaifFile
            + ":"
            + System.lineSeparator()
            + jaifContents,
        jaifContents.contains("method aMethod(I)V: @java.lang.Deprecated"));
  }

  /**
   * An inferred annotation that is redundant in the source code is not written to the output file.
   * This test is the baseline for {@link #aliasedMethodDeclarationAnnotationPreservesReturnType}.
   */
  @Test
  public void redundantReturnTypeAnnotationIsNotWritten() throws IOException {
    WholeProgramInferenceScenesStorage storage = newStorage();
    ExecutableElement unaliasedMethod = methodNamed("unaliasedMethod");
    inferRedundantReturnType(storage, unaliasedMethod);
    String jaifContents = writeJaif(storage, unaliasedMethod);
    Assert.assertTrue(
        "unaliasedMethod is absent from the .jaif file:" + System.lineSeparator() + jaifContents,
        jaifContents.contains("method unaliasedMethod()"));
    Assert.assertFalse(
        "the redundant @StringVal was written to the .jaif file:"
            + System.lineSeparator()
            + jaifContents,
        jaifContents.contains("StringVal"));
  }

  /**
   * Writing, on a method, a declaration annotation that is an alias for a type qualifier gives the
   * method's return type that qualifier. Therefore, an annotation that the method's return type has
   * in the input program is not redundant in the output file, even if whole-program inference would
   * ordinarily omit it.
   */
  @Test
  public void aliasedMethodDeclarationAnnotationPreservesReturnType() throws IOException {
    WholeProgramInferenceScenesStorage storage = newStorage();
    ExecutableElement aliasedMethod = methodNamed("aliasedMethod");
    AnnotationMirror minLen = minLenAnnotation();
    Assert.assertFalse(
        "@MinLen is not an alias for a qualifier of the Constant Value Checker",
        AnnotationUtils.areSameByName(typeFactory.canonicalAnnotation(minLen), minLen));
    Assert.assertTrue(
        "did not add @MinLen to the Scene for aliasedMethod",
        storage.addMethodDeclarationAnnotation(aliasedMethod, minLen));
    inferRedundantReturnType(storage, aliasedMethod);
    String jaifContents = writeJaif(storage, aliasedMethod);
    Assert.assertTrue(
        "@StringVal is not on the return type of aliasedMethod in the .jaif file:"
            + System.lineSeparator()
            + jaifContents,
        jaifContents.contains("StringVal"));
  }

  /**
   * An annotation that is redundant in one update of a location is written to the output file if a
   * later update of the location makes it non-redundant.
   */
  @Test
  public void annotationRedundantInEarlierUpdateIsWritten() throws IOException {
    WholeProgramInferenceScenesStorage storage = newStorage();
    ExecutableElement unaliasedMethod = methodNamed("unaliasedMethod");
    inferRedundantReturnType(storage, unaliasedMethod);
    AnnotatedTypeMirror inferredType = annotatedStringType(stringValAnnotation("x", "y"));
    AnnotatedTypeMirror declaredType = annotatedStringType(stringValAnnotation("x"));
    storage.updateStorageLocationFromAtm(
        inferredType,
        declaredType,
        storage.getReturnAnnotations(unaliasedMethod, inferredType, typeFactory),
        false);
    String jaifContents = writeJaif(storage, unaliasedMethod);
    Assert.assertTrue(
        "@StringVal is not on the return type of unaliasedMethod in the .jaif file:"
            + System.lineSeparator()
            + jaifContents,
        jaifContents.contains("StringVal"));
  }

  /**
   * Whether an inferred annotation is redundant depends on the type of the location, not on the
   * inferred type. The inferred type of a formal parameter whose type is {@code Object} can be a
   * type variable, such as the type of an argument; the default qualifier is redundant on the
   * formal parameter nonetheless.
   */
  @Test
  public void redundancyDependsOnTypeOfLocation() throws IOException {
    WholeProgramInferenceScenesStorage storage =
        new WholeProgramInferenceScenesStorage(
            ntdTypeFactory, outputDirectory.getRoot().toString());
    ExecutableElement genericMethod = methodNamed("genericMethod");
    VariableElement objectParam = (VariableElement) elements.get("objectParam");
    Assert.assertNotNull("no element named objectParam", objectParam);
    AnnotatedTypeMirror inferredType =
        AnnotatedTypeMirror.createType(typeOf("typeVarParam"), ntdTypeFactory, false);
    inferredType.addAnnotation(
        AnnotationBuilder.fromClass(ntdTypeFactory.getElementUtils(), NTDMiddle.class));
    // The current type of the formal parameter does not have the default qualifier, as when an
    // earlier round of inference wrote a different qualifier.  Otherwise, the default qualifier
    // would be omitted because the current type already has it.
    AnnotatedTypeMirror declaredType =
        AnnotatedTypeMirror.createType(typeOf("objectParam"), ntdTypeFactory, false);
    declaredType.addAnnotation(
        AnnotationBuilder.fromClass(ntdTypeFactory.getElementUtils(), NTDSide.class));
    storage.updateStorageLocationFromAtm(
        inferredType,
        declaredType,
        storage.getParameterAnnotations(
            genericMethod, 2, declaredType, objectParam, ntdTypeFactory),
        false);
    String jaifContents = writeJaif(storage, genericMethod, ntdChecker);
    Assert.assertTrue(
        "genericMethod is absent from the .jaif file:" + System.lineSeparator() + jaifContents,
        jaifContents.contains("method genericMethod("));
    Assert.assertFalse(
        "the redundant @NTDMiddle was written to the .jaif file:"
            + System.lineSeparator()
            + jaifContents,
        jaifContents.contains("NTDMiddle"));
  }

  /**
   * Returns the method in {@link #SOURCE} whose name is {@code methodName}.
   *
   * @param methodName the name of a method declared in {@link #SOURCE}
   * @return the element for that method
   */
  private static ExecutableElement methodNamed(String methodName) {
    Element result = elements.get(methodName);
    Assert.assertNotNull("no element named " + methodName, result);
    return (ExecutableElement) result;
  }

  /**
   * Infers, for the return type of {@code methodElt}, an annotation that the source code already
   * has. Whole-program inference does not write such an annotation to the output file, unless some
   * other inference for {@code methodElt} makes it non-redundant.
   *
   * @param storage the storage to record the inference in
   * @param methodElt a method whose return type is {@code String}
   */
  private void inferRedundantReturnType(
      WholeProgramInferenceScenesStorage storage, ExecutableElement methodElt) {
    AnnotationMirror stringVal = stringValAnnotation("x");
    AnnotatedTypeMirror inferredType = annotatedStringType(stringVal);
    AnnotatedTypeMirror declaredType = annotatedStringType(stringVal);
    storage.updateStorageLocationFromAtm(
        inferredType,
        declaredType,
        storage.getReturnAnnotations(methodElt, inferredType, typeFactory),
        false);
  }

  /**
   * Writes out, using {@link #checker}, the scene that contains {@code methodElt}, and returns the
   * contents of the .jaif file that was written.
   *
   * @param storage the storage to write out
   * @param methodElt a method whose scene has been modified
   * @return the contents of the .jaif file for {@code methodElt}'s class
   */
  private String writeJaif(WholeProgramInferenceScenesStorage storage, ExecutableElement methodElt)
      throws IOException {
    return writeJaif(storage, methodElt, checker);
  }

  /**
   * Writes out the scene that contains {@code methodElt}, and returns the contents of the .jaif
   * file that was written.
   *
   * @param storage the storage to write out
   * @param methodElt a method whose scene has been modified
   * @param writingChecker the checker whose type factory {@code storage} uses
   * @return the contents of the .jaif file for {@code methodElt}'s class
   */
  private String writeJaif(
      WholeProgramInferenceScenesStorage storage,
      ExecutableElement methodElt,
      BaseTypeChecker writingChecker)
      throws IOException {
    storage.setFileModified(storage.getFileForElement(methodElt));
    storage.writeResultsToFile(OutputFormat.JAIF, writingChecker);
    Path jaifFile = outputDirectoryPath().resolve("testpkg.Outer.jaif");
    Assert.assertTrue("did not write " + jaifFile, Files.exists(jaifFile));
    return new String(Files.readAllBytes(jaifFile), StandardCharsets.UTF_8);
  }

  /**
   * Returns the type {@code String}, with {@code anno} as its primary annotation.
   *
   * @param anno a type qualifier
   * @return the type {@code String} annotated with {@code anno}
   */
  private AnnotatedTypeMirror annotatedStringType(AnnotationMirror anno) {
    AnnotatedTypeMirror result =
        AnnotatedTypeMirror.createType(typeOf("aStringField"), typeFactory, false);
    result.addAnnotation(anno);
    return result;
  }

  /**
   * Returns a {@code @MinLen} annotation, which the Constant Value Checker treats as an alias for
   * the type qualifier {@code @ArrayLenRange}. {@link
   * WholeProgramInferenceScenesStorage#addMethodDeclarationAnnotation} does not check where its
   * argument can be written, only whether it is an alias for a type qualifier.
   *
   * @return a {@code @MinLen} annotation
   */
  private static AnnotationMirror minLenAnnotation() {
    return AnnotationBuilder.fromClass(typeFactory.getElementUtils(), MinLen.class);
  }

  /**
   * Returns a {@code @StringVal} annotation, which is a type qualifier of the Constant Value
   * Checker.
   *
   * @param values the strings that the annotation lists, such as "x"
   * @return a {@code @StringVal} annotation whose elements are {@code values}
   */
  private static AnnotationMirror stringValAnnotation(String... values) {
    AnnotationBuilder builder =
        new AnnotationBuilder(typeFactory.getProcessingEnv(), StringVal.class);
    builder.setValue("value", values);
    return builder.build();
  }

  /**
   * Creates a storage that writes its results into {@link #outputDirectory}.
   *
   * @return a new storage that writes its results into {@link #outputDirectory}
   */
  private WholeProgramInferenceScenesStorage newStorage() {
    return new WholeProgramInferenceScenesStorage(
        typeFactory, outputDirectory.getRoot().toString());
  }

  /**
   * Returns {@link #outputDirectory} as a path.
   *
   * @return {@link #outputDirectory} as a path
   */
  private Path outputDirectoryPath() {
    return outputDirectory.getRoot().toPath();
  }

  /**
   * Returns the {@code @Deprecated} annotation on {@code element}.
   *
   * @param element an element that is declared with a {@code @Deprecated} annotation
   * @return the {@code @Deprecated} annotation on {@code element}
   */
  private static AnnotationMirror deprecatedAnnotation(Element element) {
    for (AnnotationMirror anno : element.getAnnotationMirrors()) {
      if (AnnotationUtils.areSameByName(anno, Deprecated.class.getCanonicalName())) {
        return anno;
      }
    }
    throw new AssertionError(element + " is not annotated with @Deprecated");
  }

  /**
   * Tests that {@link #elementsOf} reports a compilation error in its argument, rather than
   * silently returning the elements that javac managed to create.
   */
  @Test
  public void uncompilableSourceIsReported() {
    // The class must be named "Outer", to match the file name that `elementsOf` uses, so that the
    // type error is the only compilation error.
    String uncompilableSource =
        String.join(
            System.lineSeparator(),
            "package testpkg;",
            "public class Outer {",
            "  int aField = \"not an int\";",
            "}");
    try {
      elementsOf(uncompilableSource);
    } catch (Error e) {
      String message = e.getMessage();
      Assert.assertTrue("unexpected message: " + message, message.startsWith("Cannot compile "));
      Assert.assertTrue("unexpected message: " + message, message.contains("incompatible types"));
      return;
    }
    Assert.fail("elementsOf did not report the compilation error in " + uncompilableSource);
  }

  /**
   * Asserts that {@link WholeProgramInferenceScenesStorage#getEnclosingClassName} returns {@code
   * expectedName} for the element of {@link #SOURCE} that is declared with name {@code
   * elementName}.
   *
   * @param expectedName the expected binary name of the enclosing class
   * @param elementName the name of a declaration in {@link #SOURCE}
   * @param expectedKind the expected kind of the element named {@code elementName}
   */
  private void assertEnclosingClassName(
      String expectedName, String elementName, ElementKind expectedKind) {
    Element element = elements.get(elementName);
    Assert.assertNotNull("no element named " + elementName, element);
    Assert.assertEquals("kind of " + elementName, expectedKind, element.getKind());
    Assert.assertEquals(
        "enclosing class of " + elementName,
        expectedName,
        WholeProgramInferenceScenesStorage.getEnclosingClassName(element));
  }

  /**
   * Compiles {@code source} and returns the element of every class, method, and variable that it
   * declares, indexed by the name of the declaration. The declarations in {@code source} must have
   * distinct names.
   *
   * @param source the text of a Java compilation unit
   * @return the elements declared in {@code source}, indexed by name
   * @throws Error if {@code source} does not compile without errors
   */
  private static Map<String, Element> elementsOf(String source) {
    JavaFileObject fileObject =
        new SimpleJavaFileObject(
            // The URI scheme must be "file:", so that ElementUtils.isElementFromSourceCode
            // returns true for the elements of the compilation unit.
            URI.create("file:///testpkg/Outer.java"), JavaFileObject.Kind.SOURCE) {
          @Override
          public CharSequence getCharContent(boolean ignoreEncodingErrors) {
            return source;
          }
        };
    JavaCompiler compiler = ToolProvider.getSystemJavaCompiler();
    DiagnosticCollector<JavaFileObject> diagnostics = new DiagnosticCollector<>();
    JavacTask task =
        (JavacTask)
            compiler.getTask(
                null,
                null,
                diagnostics,
                Collections.singletonList("-proc:none"),
                null,
                Collections.singletonList(fileObject));
    Iterable<? extends CompilationUnitTree> compilationUnits;
    try {
      compilationUnits = task.parse();
      task.analyze();
    } catch (IOException e) {
      throw new Error("Cannot compile " + source, e);
    }
    // Without this check, a compilation error in `source` would be reported only as a missing
    // element, which is much harder to diagnose.
    StringBuilder errors = new StringBuilder();
    for (Diagnostic<? extends JavaFileObject> diagnostic : diagnostics.getDiagnostics()) {
      if (diagnostic.getKind() == Diagnostic.Kind.ERROR) {
        errors.append(System.lineSeparator());
        errors.append(diagnostic);
      }
    }
    if (errors.length() != 0) {
      throw new Error("Cannot compile " + source + errors);
    }
    Trees trees = Trees.instance(task);
    Map<String, Element> result = new LinkedHashMap<>();
    TreePathScanner<Void, Void> scanner =
        new TreePathScanner<Void, Void>() {
          @Override
          public Void visitClass(ClassTree tree, Void p) {
            recordElement();
            return super.visitClass(tree, p);
          }

          @Override
          public Void visitMethod(MethodTree tree, Void p) {
            recordElement();
            return super.visitMethod(tree, p);
          }

          @Override
          public Void visitVariable(VariableTree tree, Void p) {
            recordElement();
            return super.visitVariable(tree, p);
          }

          /** Adds the element at the current path to {@code result}. */
          private void recordElement() {
            Element element = trees.getElement(getCurrentPath());
            if (element == null) {
              return;
            }
            // Every class has a constructor, so qualify each constructor by its class name.
            String key =
                element.getKind() == ElementKind.CONSTRUCTOR
                    ? element.getEnclosingElement().getSimpleName() + ".<init>"
                    : element.getSimpleName().toString();
            Element previous = result.put(key, element);
            if (previous != null) {
              throw new Error("Duplicate declaration name " + key);
            }
          }
        };
    for (CompilationUnitTree compilationUnit : compilationUnits) {
      scanner.scan(new TreePath(compilationUnit), null);
    }
    return result;
  }
}
