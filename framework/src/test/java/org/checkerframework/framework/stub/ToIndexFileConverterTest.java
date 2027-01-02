package org.checkerframework.framework.stub;

import com.github.javaparser.StaticJavaParser;
import com.github.javaparser.ast.CompilationUnit;
import com.github.javaparser.ast.body.TypeDeclaration;
import com.github.javaparser.ast.type.ClassOrInterfaceType;
import com.github.javaparser.ast.type.Type;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import javax.tools.JavaCompiler;
import javax.tools.StandardJavaFileManager;
import javax.tools.ToolProvider;
import org.checkerframework.afu.scenelib.el.AClass;
import org.checkerframework.afu.scenelib.el.AElement;
import org.checkerframework.afu.scenelib.el.AField;
import org.checkerframework.afu.scenelib.el.AMethod;
import org.checkerframework.afu.scenelib.el.AScene;
import org.checkerframework.afu.scenelib.el.ATypeElement;
import org.checkerframework.afu.scenelib.el.AnnotationDef;
import org.checkerframework.afu.scenelib.el.TypePathEntry;
import org.checkerframework.afu.scenelib.io.IndexFileParser;
import org.junit.Assert;
import org.junit.Assume;
import org.junit.Test;

/** Tests for {@link ToIndexFileConverter}. */
public class ToIndexFileConverterTest {

  // The asm library is on this test's runtime classpath but not on its compile classpath, so the
  // following two constants are written literally rather than as references to fields of
  // org.objectweb.asm.TypePath.

  /**
   * The {@code step} value of a {@link TypePathEntry} that steps from a parameterized type to one
   * of its type arguments; that is, {@code org.objectweb.asm.TypePath.TYPE_ARGUMENT}.
   */
  private static final int TYPE_ARGUMENT = 3;

  /**
   * The {@code step} value of a {@link TypePathEntry} that steps from a wildcard to its bound; that
   * is, {@code org.objectweb.asm.TypePath.WILDCARD_BOUND}.
   */
  private static final int WILDCARD_BOUND = 2;

  /** The type path entry for the first type argument of a type. */
  private static final TypePathEntry firstTypeArgument = TypePathEntry.create(TYPE_ARGUMENT, 0);

  /** The type path entry for the bound of a wildcard. */
  private static final TypePathEntry wildcardBound = TypePathEntry.create(WILDCARD_BOUND, 0);

  /** The type path entry for the component type of an array type. */
  private static final TypePathEntry arrayElement = TypePathEntry.ARRAY_ELEMENT;

  /** The type path of the type argument of a type: {@code List<HERE>}. */
  private static final List<TypePathEntry> outerTypeArgument = Arrays.asList(firstTypeArgument);

  /** The type path of the type argument of a type argument: {@code List<List<HERE>>}. */
  private static final List<TypePathEntry> innerTypeArgument =
      Arrays.asList(firstTypeArgument, firstTypeArgument);

  /** The converter used by the {@code getJVML} tests. */
  private final ToIndexFileConverter converter =
      new ToIndexFileConverter(null, Collections.emptyList(), new AScene(), Collections.emptyMap());

  /**
   * Converts a stub file to a JAIF.
   *
   * @param stubFileLines the lines of the stub file
   * @return the JAIF that {@link ToIndexFileConverter} produces for the stub file
   */
  private static String convert(String... stubFileLines) throws Exception {
    return convert(new AScene(), stubFileLines);
  }

  /**
   * Converts a stub file to a JAIF, adding the stub file's information to a scene.
   *
   * @param scene the scene to augment
   * @param stubFileLines the lines of the stub file
   * @return the JAIF that {@link ToIndexFileConverter} produces for the stub file
   */
  private static String convert(AScene scene, String... stubFileLines) throws Exception {
    return convert(scene, Collections.emptyMap(), stubFileLines);
  }

  /**
   * Converts a stub file to a JAIF, adding the stub file's information to a scene.
   *
   * @param scene the scene to augment
   * @param annotationDefs the annotation definitions in the JAIF file that {@code scene} was read
   *     from
   * @param stubFileLines the lines of the stub file
   * @return the JAIF that {@link ToIndexFileConverter} produces for the stub file
   */
  private static String convert(
      AScene scene, Map<String, AnnotationDef> annotationDefs, String... stubFileLines)
      throws Exception {
    String stubFile = String.join(System.lineSeparator(), stubFileLines);
    ByteArrayInputStream in = new ByteArrayInputStream(stubFile.getBytes(StandardCharsets.UTF_8));
    ByteArrayOutputStream out = new ByteArrayOutputStream();
    ToIndexFileConverter.convert(scene, annotationDefs, in, out);
    return out.toString(StandardCharsets.UTF_8.name());
  }

  /**
   * Converts a stub file, and returns the scene.
   *
   * @param stubFileLines the lines of the stub file
   * @return the scene that {@link ToIndexFileConverter} populates from the stub file
   */
  private static AScene sceneOfStub(String... stubFileLines) throws Exception {
    AScene scene = new AScene();
    convert(scene, stubFileLines);
    return scene;
  }

  /**
   * Converts a stub file that declares a class {@code p.C}, and returns the class.
   *
   * @param stubFileLines the lines of the stub file
   * @return the scene element for class {@code p.C}
   */
  private static AClass classOfStub(String... stubFileLines) throws Exception {
    AScene scene = sceneOfStub(stubFileLines);
    AClass clazz = scene.classes.get("p.C");
    Assert.assertNotNull("no scene element for class p.C", clazz);
    return clazz;
  }

  /**
   * Converts a stub file that declares a class {@code p.C}, and returns the given method.
   *
   * @param method the JVML representation of a method of {@code p.C}
   * @param stubFileLines the lines of the stub file
   * @return the scene element for {@code method}
   */
  private static AMethod methodOfStub(String method, String... stubFileLines) throws Exception {
    AMethod m = classOfStub(stubFileLines).methods.get(method);
    Assert.assertNotNull("no scene element for method " + method, m);
    return m;
  }

  /**
   * Asserts that {@code jaif} declares {@code method} in {@code className}.
   *
   * @param jaif a JAIF
   * @param className the name of a class, without its package; a {@code $} separates a nested class
   *     from its enclosing class
   * @param method the JVML representation of a method, such as {@code "myMethod(I)V"}
   */
  private static void assertMethod(String jaif, String className, String method) {
    if (!hasMethod(jaif, className, method)) {
      Assert.fail("no method " + method + " in class " + className + System.lineSeparator() + jaif);
    }
  }

  /**
   * Asserts that {@code jaif} does not declare {@code method} in {@code className}.
   *
   * @param jaif a JAIF
   * @param className the name of a class, without its package; a {@code $} separates a nested class
   *     from its enclosing class
   * @param method the JVML representation of a method, such as {@code "myMethod(I)V"}
   */
  private static void assertNoMethod(String jaif, String className, String method) {
    if (hasMethod(jaif, className, method)) {
      Assert.fail(
          "unexpected method " + method + " in class " + className + System.lineSeparator() + jaif);
    }
  }

  /**
   * Asserts that {@code jaif} declares, in {@code className}, a method named {@code methodName},
   * whatever its descriptor.
   *
   * @param jaif a JAIF
   * @param className the name of a class, without its package; a {@code $} separates a nested class
   *     from its enclosing class
   * @param methodName the name of a method, such as {@code "myMethod"}
   */
  private static void assertMethodNamed(String jaif, String className, String methodName) {
    String methodPrefix = "method " + methodName + "(";
    String currentClass = null;
    for (String line : jaif.split("\\R")) {
      if (line.startsWith("class ") && line.contains(":")) {
        currentClass = line.substring("class ".length(), line.indexOf(':'));
      } else if (className.equals(currentClass) && line.strip().startsWith(methodPrefix)) {
        return;
      }
    }
    Assert.fail(
        "no method named " + methodName + " in class " + className + System.lineSeparator() + jaif);
  }

  /**
   * Returns true if {@code jaif} declares {@code method} in {@code className}.
   *
   * @param jaif a JAIF
   * @param className the name of a class, without its package; a {@code $} separates a nested class
   *     from its enclosing class
   * @param method the JVML representation of a method, such as {@code "myMethod(I)V"}
   * @return true if {@code jaif} declares {@code method} in {@code className}
   */
  private static boolean hasMethod(String jaif, String className, String method) {
    // A class or method header may be followed by the declaration's annotations, as in
    // "class C: @A" or "method m()V: @A".
    String methodHeader = "method " + method + ":";
    String currentClass = null;
    for (String line : jaif.split("\\R")) {
      if (line.startsWith("class ") && line.contains(":")) {
        currentClass = line.substring("class ".length(), line.indexOf(':'));
      } else if (className.equals(currentClass)) {
        String stripped = line.strip();
        if (stripped.equals(methodHeader) || stripped.startsWith(methodHeader + " ")) {
          return true;
        }
      }
    }
    return false;
  }

  /**
   * Converts a stub file that declares a class {@code p.C}, and returns the scene element for the
   * first parameter of the given method.
   *
   * @param method the JVML representation of a method of {@code p.C}
   * @param stubFileLines the lines of the stub file
   * @return the scene element for the first parameter of {@code method}
   */
  private static AField firstParameter(String method, String... stubFileLines) throws Exception {
    AField param = methodOfStub(method, stubFileLines).parameters.get(0);
    Assert.assertNotNull("no scene element for the first parameter of " + method, param);
    return param;
  }

  /** A method's JVML descriptor uses the fully qualified name of a class on the classpath. */
  @Test
  public void testResolveClassOnClasspath() throws Exception {
    String jaif =
        convert(
            "package p;",
            "import org.checkerframework.framework.stub.ToIndexFileConverter;",
            "class MyClass {",
            "  void myMethod(ToIndexFileConverter c) {}",
            "}");
    assertMethod(
        jaif, "MyClass", "myMethod(Lorg/checkerframework/framework/stub/ToIndexFileConverter;)V");
  }

  /**
   * The members and declaration annotations of a nested class, enum, or record belong to the nested
   * type, not to the class that encloses it.
   */
  @Test
  public void testNestedTypeMembers() throws Exception {
    AScene scene = new AScene();
    String jaif =
        convert(
            scene,
            "package mypackage;",
            "class MyClass {",
            "  @A class MyNestedClass {",
            "    void myNestedMethod() {}",
            "  }",
            "  @B enum MyEnum {",
            "    A;",
            "    void myEnumMethod() {}",
            "  }",
            "  @D record MyRecord(int x) {",
            "    void myRecordMethod() {}",
            "  }",
            "}");
    assertMethod(jaif, "MyClass$MyNestedClass", "myNestedMethod()V");
    assertMethod(jaif, "MyClass$MyEnum", "myEnumMethod()V");
    assertMethod(jaif, "MyClass$MyRecord", "myRecordMethod()V");
    assertNoMethod(jaif, "MyClass", "myNestedMethod()V");
    assertNoMethod(jaif, "MyClass", "myEnumMethod()V");
    assertNoMethod(jaif, "MyClass", "myRecordMethod()V");

    AClass myClass = scene.classes.get("mypackage.MyClass");
    Assert.assertNotNull("no scene element for class MyClass", myClass);
    String[][] nestedTypes = {{"MyNestedClass", "A"}, {"MyEnum", "B"}, {"MyRecord", "D"}};
    for (String[] nestedType : nestedTypes) {
      String name = nestedType[0];
      String anno = nestedType[1];
      AClass nested = scene.classes.get("mypackage.MyClass$" + name);
      Assert.assertNotNull("no scene element for " + name, nested);
      Assert.assertNotNull("@" + anno + " was not recorded on " + name, nested.lookup(anno));
      Assert.assertNull("@" + anno + " was recorded on MyClass", myClass.lookup(anno));
    }
  }

  /** An enum constant with a class body does not crash the converter. */
  @Test
  public void testEnumConstantWithClassBody() throws Exception {
    String jaif =
        convert(
            "package p;",
            "enum MyEnum {",
            "  A {",
            "    void myConstantMethod() {}",
            "  };",
            "  void myEnumMethod() {}",
            "}");
    assertMethod(jaif, "MyEnum", "myEnumMethod()V");
    // The method must not appear under any class, such as one for the constant's class body.
    Assert.assertFalse(jaif, jaif.contains("myConstantMethod"));
  }

  /**
   * A single-type import shadows a class of the same name in the current package, which in turn
   * shadows a class imported on demand.
   */
  @Test
  public void testResolvePrecedence() throws Exception {
    String jaif =
        convert(
            "package java.lang.reflect;",
            "import java.sql.Array;",
            "class MyClass {",
            "  void myMethod(Array a) {}",
            "}");
    assertMethod(jaif, "MyClass", "myMethod(Ljava/sql/Array;)V");
    jaif =
        convert(
            "package java.lang.reflect;",
            "import java.sql.*;",
            "class MyClass {",
            "  void myMethod(Array a) {}",
            "}");
    assertMethod(jaif, "MyClass", "myMethod(Ljava/lang/reflect/Array;)V");
  }

  /** A single-type import shadows a type of the same name in the current package. */
  @Test
  public void testSingleTypeImportShadowsCurrentPackage() throws Exception {
    String jaif =
        convert(
            "package java.util;",
            "import java.awt.List;",
            "class MyClass {",
            "  void myMethod(List l) {}",
            "}");
    assertMethod(jaif, "MyClass", "myMethod(Ljava/awt/List;)V");
  }

  /** A type in the current package shadows a type of the same name that is imported on demand. */
  @Test
  public void testCurrentPackageShadowsOnDemandImport() throws Exception {
    String jaif =
        convert(
            "package java.util;",
            "import java.awt.*;",
            "class MyClass {",
            "  void myMethod(List l) {}",
            "}");
    assertMethod(jaif, "MyClass", "myMethod(Ljava/util/List;)V");
  }

  /** A single-type import shadows a class of the same name in the stub file's own package. */
  @Test
  public void testSingleTypeImportShadowsOwnPackage() throws Exception {
    // Both org.checkerframework.framework.util.PurityChecker and
    // org.checkerframework.dataflow.util.PurityChecker are on the classpath.
    String jaif =
        convert(
            "package org.checkerframework.framework.util;",
            "import org.checkerframework.dataflow.util.PurityChecker;",
            "class MyClass {",
            "  void myMethod(PurityChecker c) {}",
            "}");
    assertMethod(jaif, "MyClass", "myMethod(Lorg/checkerframework/dataflow/util/PurityChecker;)V");
  }

  /** A qualified type name refers to the type that it names, regardless of imports. */
  @Test
  public void testQualifiedTypeIgnoresImports() throws Exception {
    String jaif =
        convert(
            "package p;",
            "import java.util.List;",
            "class MyClass {",
            "  void myMethod(java.awt.List l) {}",
            "}");
    assertMethod(jaif, "MyClass", "myMethod(Ljava/awt/List;)V");
  }

  /** A method's JVML descriptor uses the binary name of an imported nested class. */
  @Test
  public void testImportedNestedClass() throws Exception {
    String jaif =
        convert(
            "package p;",
            "import java.util.Map.Entry;",
            "import java.lang.Character.*;",
            "class MyClass {",
            "  void myMethod(Entry e) {}",
            "  void myOtherMethod(UnicodeBlock b) {}",
            "}");
    assertMethod(jaif, "MyClass", "myMethod(Ljava/util/Map$Entry;)V");
    assertMethod(jaif, "MyClass", "myOtherMethod(Ljava/lang/Character$UnicodeBlock;)V");
  }

  /** A method's JVML descriptor uses a fully qualified name that appears in the stub file. */
  @Test
  public void testFullyQualifiedName() throws Exception {
    String jaif =
        convert("package p;", "class MyClass {", "  void myMethod(java.util.List<?> l) {}", "}");
    assertMethod(jaif, "MyClass", "myMethod(Ljava/util/List;)V");
  }

  /** A method's JVML descriptor uses the binary name of a nested class. */
  @Test
  public void testNestedClass() throws Exception {
    String jaif =
        convert(
            "package p;",
            "import java.util.Map;",
            "class MyClass {",
            "  void myMethod(java.util.Map.Entry<?, ?> e1, Map.Entry<?, ?> e2) {}",
            "}");
    assertMethod(jaif, "MyClass", "myMethod(Ljava/util/Map$Entry;Ljava/util/Map$Entry;)V");
  }

  /**
   * The first identifier of a qualified name is not a subpackage of the stub file's package: in
   * package {@code java}, the name {@code util.List} does not refer to {@code java.util.List}.
   */
  @Test
  public void testQualifiedNameIsNotRelativeToPackage() throws Exception {
    String jaif =
        convert("package java;", "class MyClass {", "  void myMethod(util.List l) {}", "}");
    assertMethod(jaif, "MyClass", "myMethod(Lutil/List;)V");
  }

  /** A single-type import does not supply part of a package name. */
  @Test
  public void testImportDoesNotSupplyPartialPackage() throws Exception {
    // `util.Map` does not refer to java.util.Map, so the name is unresolvable.
    String jaif =
        convert(
            "package mypackage;",
            "import java.util.Map;",
            "class MyClass {",
            "  void myMethod(util.Map m) {}",
            "}");
    assertMethod(jaif, "MyClass", "myMethod(Lutil/Map;)V");
  }

  /**
   * The first identifier of a qualified name is not a subpackage of a package that is imported on
   * demand: with {@code import java.*;}, the name {@code util.List} does not refer to {@code
   * java.util.List}.
   */
  @Test
  public void testOnDemandImportDoesNotSupplySubpackage() throws Exception {
    String jaif =
        convert(
            "package mypackage;",
            "import java.*;",
            "class MyClass {",
            "  void myMethod(util.List l) {}",
            "}");
    assertMethod(jaif, "MyClass", "myMethod(Lutil/List;)V");
  }

  /**
   * The first identifier of a qualified name is not a subpackage of {@code java.lang}, which every
   * compilation unit imports on demand: the name {@code reflect.Array} does not refer to {@code
   * java.lang.reflect.Array}.
   */
  @Test
  public void testImplicitJavaLangImportDoesNotSupplySubpackage() throws Exception {
    String jaif =
        convert(
            "package mypackage;", "class MyClass {", "  void myMethod(reflect.Array a) {}", "}");
    assertMethod(jaif, "MyClass", "myMethod(Lreflect/Array;)V");
  }

  /** A method's JVML descriptor uses the erasure of each type variable. */
  @Test
  public void testTypeVariableErasure() throws Exception {
    String jaif =
        convert(
            "package p;",
            "import java.util.List;",
            "class MyClass<S extends CharSequence> {",
            "  <T extends Number, U> void myMethod(T t, U u, S s, Object o) {}",
            "  <V extends List<?>> void myOtherMethod(V v) {}",
            "}");
    assertMethod(
        jaif,
        "MyClass",
        "myMethod(Ljava/lang/Number;Ljava/lang/Object;Ljava/lang/CharSequence;Ljava/lang/Object;)V");
    assertMethod(jaif, "MyClass", "myOtherMethod(Ljava/util/List;)V");
  }

  /** A type variable with multiple bounds erases to its first bound. */
  @Test
  public void testIntersectionBoundErasure() throws Exception {
    String jaif =
        convert(
            "package p;",
            "class MyClass {",
            "  <T extends Number & Comparable<T>> void myMethod(T t) {}",
            "}");
    assertMethod(jaif, "MyClass", "myMethod(Ljava/lang/Number;)V");
  }

  /** A type variable whose bound is a fully qualified name erases to that name. */
  @Test
  public void testFullyQualifiedTypeVariableBound() throws Exception {
    String jaif =
        convert(
            "package p;",
            "class MyClass {",
            "  <T extends java.util.List<?>, U extends java.util.Map.Entry<?, ?>>",
            "  void myMethod(T t, U u) {}",
            "}");
    assertMethod(jaif, "MyClass", "myMethod(Ljava/util/List;Ljava/util/Map$Entry;)V");
  }

  /** A varargs parameter whose element type is a type variable has the erasure's array type. */
  @Test
  public void testTypeVariableVarargs() throws Exception {
    String jaif =
        convert(
            "package p;",
            "class MyClass<S extends CharSequence> {",
            "  <T extends Number> void myMethod(T... ts) {}",
            "  void myOtherMethod(S[]... ss) {}",
            "}");
    assertMethod(jaif, "MyClass", "myMethod([Ljava/lang/Number;)V");
    assertMethod(jaif, "MyClass", "myOtherMethod([[Ljava/lang/CharSequence;)V");
  }

  /** A varargs parameter whose element type is a stub-declared type uses that type's name. */
  @Test
  public void testStubDeclaredTypeVarargs() throws Exception {
    String jaif =
        convert(
            "package p;",
            "class Local {",
            "  class Inner {}",
            "}",
            "class MyClass {",
            "  void myMethod(Local... ls) {}",
            "  void myOtherMethod(Local.Inner[]... is) {}",
            "}");
    assertMethod(jaif, "MyClass", "myMethod([Lp/Local;)V");
    assertMethod(jaif, "MyClass", "myOtherMethod([[Lp/Local$Inner;)V");
  }

  /** A type that the stub file declares is qualified by the stub file's package. */
  @Test
  public void testStubDeclaredType() throws Exception {
    String jaif =
        convert(
            "package p;",
            "class Local {}",
            "class MyClass {",
            "  void myMethod(Local l) {}",
            "  <T extends Local> void myOtherMethod(T t) {}",
            "}");
    assertMethod(jaif, "MyClass", "myMethod(Lp/Local;)V");
    assertMethod(jaif, "MyClass", "myOtherMethod(Lp/Local;)V");
  }

  /** A type that another package of the stub file declares gets its binary name. */
  @Test
  public void testTypeDeclaredInOtherPackageOfStubFile() throws Exception {
    String jaif =
        convert(
            "package p;",
            "import q.Outer;",
            "class MyClass {",
            "  void myMethod(Outer.Inner i, q.Outer.Inner j) {}",
            "}",
            "package q;",
            "class Outer {",
            "  class Inner {}",
            "}");
    assertMethod(jaif, "MyClass", "myMethod(Lq/Outer$Inner;Lq/Outer$Inner;)V");
  }

  /**
   * A member type that the stub file does not declare, of a type that another compilation unit of
   * the stub file declares, gets the binary name that it would get if the same compilation unit
   * declared that type.
   */
  @Test
  public void testUndeclaredMemberOfTypeInOtherCompilationUnit() throws Exception {
    String jaif =
        convert(
            "package p;",
            "import q.Outer;",
            "class MyClass {",
            "  void myMethod(Outer.Missing m, q.Outer.Missing n, B.Missing o) {}",
            "}",
            "package q;",
            "class Outer {}",
            "package p;",
            "class B {}");
    assertMethod(jaif, "MyClass", "myMethod(Lq/Outer$Missing;Lq/Outer$Missing;Lp/B$Missing;)V");
  }

  /**
   * Searching for a member type in a deep hierarchy of interfaces whose supertypes form diamonds
   * takes time that is polynomial, not exponential, in the depth of the hierarchy, even for a name,
   * such as {@code Missing}, that no type in the hierarchy declares.
   */
  @Test(timeout = 60_000)
  public void testInheritedMemberTypeInDiamondHierarchy() throws Exception {
    int depth = 30;
    List<String> lines = new ArrayList<>();
    lines.add("package p;");
    lines.add("class MyClass implements A0 {");
    lines.add("  void myMethod(MyClass.Member m, MyClass.Missing s) {}");
    lines.add("}");
    for (int i = 0; i < depth; i++) {
      String supertypes = "A" + (i + 1) + ", B" + (i + 1);
      lines.add("interface A" + i + " extends " + supertypes + " {}");
      lines.add("interface B" + i + " extends " + supertypes + " {}");
    }
    lines.add("interface A" + depth + " { class Member {} }");
    lines.add("interface B" + depth + " {}");
    String jaif = convert(lines.toArray(new String[0]));
    assertMethod(jaif, "MyClass", "myMethod(Lp/A" + depth + "$Member;Lp/MyClass$Missing;)V");
  }

  /**
   * Searching for a member type in a deep hierarchy of interfaces whose supertypes form diamonds,
   * and whose deepest interfaces extend the first one, takes time that is not exponential in the
   * depth of the hierarchy, even though every path leads back to a type whose search is in
   * progress. Such cyclic inheritance is illegal.
   */
  @Test(timeout = 60_000)
  public void testInheritedMemberTypeInCyclicDiamondHierarchy() throws Exception {
    int depth = 30;
    List<String> lines = new ArrayList<>();
    lines.add("package p;");
    lines.add("class MyClass implements A0 {");
    lines.add("  void myMethod(MyClass.Missing s) {}");
    lines.add("}");
    for (int i = 0; i < depth; i++) {
      String supertypes = "A" + (i + 1) + ", B" + (i + 1);
      lines.add("interface A" + i + " extends " + supertypes + " {}");
      lines.add("interface B" + i + " extends " + supertypes + " {}");
    }
    lines.add("interface A" + depth + " extends A0 {}");
    lines.add("interface B" + depth + " extends A0 {}");
    String jaif = convert(lines.toArray(new String[0]));
    assertMethod(jaif, "MyClass", "myMethod(Lp/MyClass$Missing;)V");
  }

  /**
   * Searching for a member type in a cyclic hierarchy, in which each path to a type has different
   * types whose search is in progress, takes time that is not exponential in the depth of the
   * hierarchy. Each interface of a layer extends both interfaces of the next layer, the interfaces
   * of the last layer extend {@code T}, and {@code T} extends every interface. Such cyclic
   * inheritance is illegal, so the converter gives up the search. It nonetheless resolves a name,
   * such as {@code String}, that denotes no inherited member type, and it issues only one warning
   * about the name no matter how many times the stub file uses the name.
   */
  @Test(timeout = 60_000)
  public void testInheritedMemberTypeInCyclicLayeredHierarchy() throws Exception {
    int depth = 30;
    List<String> lines = new ArrayList<>();
    lines.add("package p;");
    lines.add("class MyClass implements A0 {");
    lines.add("  void myMethod(MyClass.Missing s) {}");
    lines.add("  void useString1(String s) {}");
    lines.add("  void useString2(String s) {}");
    lines.add("  void useString3(String s) {}");
    lines.add("}");
    StringBuilder everyInterface = new StringBuilder("A0");
    for (int i = 0; i < depth; i++) {
      String supertypes = "A" + (i + 1) + ", B" + (i + 1);
      lines.add("interface A" + i + " extends " + supertypes + " {}");
      lines.add("interface B" + i + " extends " + supertypes + " {}");
      everyInterface.append(", ").append(supertypes);
    }
    lines.add("interface A" + depth + " extends T {}");
    lines.add("interface B" + depth + " extends T {}");
    lines.add("interface T extends " + everyInterface + " {}");
    PrintStream originalErr = System.err;
    ByteArrayOutputStream err = new ByteArrayOutputStream();
    String jaif;
    System.setErr(new PrintStream(err, true, StandardCharsets.UTF_8.name()));
    try {
      jaif = convert(lines.toArray(new String[0]));
    } finally {
      System.setErr(originalErr);
    }
    assertMethod(jaif, "MyClass", "myMethod(Lp/MyClass$Missing;)V");
    assertMethod(jaif, "MyClass", "useString1(Ljava/lang/String;)V");
    assertMethod(jaif, "MyClass", "useString2(Ljava/lang/String;)V");
    assertMethod(jaif, "MyClass", "useString3(Ljava/lang/String;)V");
    String warnings = err.toString(StandardCharsets.UTF_8.name());
    Assert.assertEquals(
        "warnings about String in: " + warnings,
        1,
        warnings.split("searches for member type String ", -1).length - 1);
  }

  /**
   * In package {@code p}, the name {@code q.Outer} does not refer to a type in subpackage {@code
   * p.q}, even if the stub file declares one.
   */
  @Test
  public void testStubFileSubpackageIsNotInCurrentPackage() throws Exception {
    String jaif =
        convert(
            "package p;",
            "class MyClass {",
            "  void myMethod(q.Outer o) {}",
            "}",
            "package p.q;",
            "class Outer {}",
            "package q;",
            "class Outer {}");
    assertMethod(jaif, "MyClass", "myMethod(Lq/Outer;)V");
  }

  /** A type that the stub file declares in {@code java.lang} is implicitly imported. */
  @Test
  public void testStubFileJavaLangTypeIsImplicitlyImported() throws Exception {
    String jaif =
        convert(
            "package p;",
            "class MyClass {",
            "  void myMethod(StubOnlyType t) {}",
            "}",
            "package java.lang;",
            "public class StubOnlyType {}");
    assertMethod(jaif, "MyClass", "myMethod(Ljava/lang/StubOnlyType;)V");
  }

  /**
   * A type that the stub file declares is qualified by the stub file's package, even where it is
   * used before its declaration.
   */
  @Test
  public void testStubDeclaredTypeUsedBeforeDeclaration() throws Exception {
    String jaif =
        convert(
            "package mypackage;",
            "class MyClass {",
            "  void myMethod(MyOtherClass c) {}",
            "}",
            "class MyOtherClass {",
            "  void myOtherMethod(MyClass c) {}",
            "}");
    assertMethod(jaif, "MyClass", "myMethod(Lmypackage/MyOtherClass;)V");
    assertMethod(jaif, "MyOtherClass", "myOtherMethod(Lmypackage/MyClass;)V");
  }

  /**
   * A nested class that the stub file declares gets its binary name, qualified by the stub file's
   * package.
   */
  @Test
  public void testStubDeclaredNestedType() throws Exception {
    String jaif =
        convert(
            "package mypackage;",
            "class MyClass {",
            "  void myMethod(MyOtherClass.MyNestedClass c) {}",
            "}",
            "class MyOtherClass {",
            "  class MyNestedClass {",
            "    class MyDoublyNestedClass {}",
            "    void myNestedMethod(MyDoublyNestedClass c, MyOtherClass o) {}",
            "  }",
            "  void myOtherMethod(MyNestedClass c) {}",
            "}");
    assertMethod(jaif, "MyClass", "myMethod(Lmypackage/MyOtherClass$MyNestedClass;)V");
    assertMethod(jaif, "MyOtherClass", "myOtherMethod(Lmypackage/MyOtherClass$MyNestedClass;)V");
    assertMethod(
        jaif,
        "MyOtherClass$MyNestedClass",
        "myNestedMethod(Lmypackage/MyOtherClass$MyNestedClass$MyDoublyNestedClass;"
            + "Lmypackage/MyOtherClass;)V");
  }

  /** A class declared in the stub file shadows a class of the same name on the classpath. */
  @Test
  public void testStubFileDeclarationShadowsClasspath() throws Exception {
    // org.checkerframework.dataflow.util.PurityChecker is on the classpath.
    String jaif =
        convert(
            "package mypackage;",
            "import org.checkerframework.dataflow.util.PurityChecker;",
            "class MyClass {",
            "  class PurityChecker {}",
            "  void myMethod(PurityChecker c) {}",
            "}");
    assertMethod(jaif, "MyClass", "myMethod(Lmypackage/MyClass$PurityChecker;)V");
  }

  /** A nested class shadows a type parameter of an enclosing class. */
  @Test
  public void testNestedClassShadowsTypeParameter() throws Exception {
    String jaif =
        convert(
            "package mypackage;",
            "class MyClass<E> {",
            "  void myMethod(E e) {}",
            "  class MyNestedClass {",
            "    class E {}",
            "    void myNestedMethod(E e) {}",
            "  }",
            "}");
    assertMethod(jaif, "MyClass", "myMethod(Ljava/lang/Object;)V");
    assertMethod(
        jaif, "MyClass$MyNestedClass", "myNestedMethod(Lmypackage/MyClass$MyNestedClass$E;)V");
  }

  /** The stub file may refer to one of its own types by the type's fully qualified name. */
  @Test
  public void testFullyQualifiedNameOfStubFileType() throws Exception {
    String jaif =
        convert(
            "package mypackage;",
            "class MyClass {",
            "  void myMethod(mypackage.MyOtherClass.MyNestedClass c) {}",
            "}",
            "class MyOtherClass {",
            "  class MyNestedClass {}",
            "}");
    assertMethod(jaif, "MyClass", "myMethod(Lmypackage/MyOtherClass$MyNestedClass;)V");
  }

  /**
   * A name that is qualified by the stub file's package does not name a type of the stub file if
   * the rest of the name repeats the package.
   */
  @Test
  public void testPackageQualifiedNameIsNotQualifiedTwice() throws Exception {
    String jaif =
        convert(
            "package p;", "class MyClass {", "  void myMethod(p.p.Foo f) {}", "}", "class Foo {}");
    assertMethod(jaif, "MyClass", "myMethod(Lp/p/Foo;)V");
  }

  /** A single-type import makes available a type that the stub file declares. */
  @Test
  public void testSingleTypeImportOfStubFileType() throws Exception {
    String jaif =
        convert(
            "package mypackage;",
            "import mypackage.MyOtherClass.MyNestedClass;",
            "class MyClass {",
            "  void myMethod(MyNestedClass c) {}",
            "}",
            "class MyOtherClass {",
            "  class MyNestedClass {}",
            "}");
    assertMethod(jaif, "MyClass", "myMethod(Lmypackage/MyOtherClass$MyNestedClass;)V");
  }

  /** An import on demand makes available the types that the stub file declares. */
  @Test
  public void testOnDemandImportOfStubFileType() throws Exception {
    String jaif =
        convert(
            "package mypackage;",
            "import mypackage.MyOtherClass.*;",
            "class MyClass {",
            "  void myMethod(MyNestedClass c) {}",
            "}",
            "class MyOtherClass {",
            "  class MyNestedClass {}",
            "}");
    assertMethod(jaif, "MyClass", "myMethod(Lmypackage/MyOtherClass$MyNestedClass;)V");
  }

  /**
   * Once the first identifier of a qualified name names a member type, the remaining identifiers
   * are resolved within that member type, even if the stub file does not declare them.
   */
  @Test
  public void testQualifiedNameIsResolvedWithinMemberType() throws Exception {
    String jaif =
        convert(
            "package mypackage;",
            "import java.util.Map;",
            "class MyClass {",
            "  static class Map {}",
            "  void myMethod(Map.Entry e) {}",
            "}");
    assertMethod(jaif, "MyClass", "myMethod(Lmypackage/MyClass$Map$Entry;)V");
  }

  /** A member type that a stub-declared type inherits from a classpath supertype is found. */
  @Test
  public void testInheritedMemberTypeFromClasspath() throws Exception {
    String jaif =
        convert(
            "package mypackage;",
            "import java.util.Map;",
            "class MyClass {",
            "  abstract static class Map implements java.util.Map<String, String> {}",
            "  void myMethod(Map.Entry e) {}",
            "}");
    assertMethod(jaif, "MyClass", "myMethod(Ljava/util/Map$Entry;)V");
  }

  /** A member type that a stub-declared type inherits from a stub-declared supertype is found. */
  @Test
  public void testInheritedMemberTypeFromStub() throws Exception {
    String jaif =
        convert(
            "package p;",
            "class Super {",
            "  static class Inner {}",
            "  private static class Hidden {}",
            "}",
            "class Sub extends Super {}",
            "class MyClass {",
            "  void myMethod(Sub.Inner x) {}",
            "  void myOtherMethod(Sub.Hidden x) {}",
            "}");
    assertMethod(jaif, "MyClass", "myMethod(Lp/Super$Inner;)V");
    // A private member type is not inherited.
    assertMethod(jaif, "MyClass", "myOtherMethod(Lp/Sub$Hidden;)V");
  }

  /**
   * A package-private member type of a classpath supertype is not inherited by a subclass in
   * another package, so a member type of the same name that another supertype declares is found
   * instead.
   */
  @Test
  public void testInheritedMemberTypeIsAccessible() throws Exception {
    String jaif =
        convert(
            "package p;",
            "class Sub extends org.checkerframework.framework.stub.inheritanceb.Middle {}",
            "class MyClass {",
            "  void myMethod(Sub.Inner x) {}",
            "}");
    assertMethod(
        jaif, "MyClass", "myMethod(Lorg/checkerframework/framework/stub/inheritanceb/I$Inner;)V");

    // The inheritance path leaves the package of Base and returns to it, so Base.Inner is still not
    // inherited.
    jaif =
        convert(
            "package org.checkerframework.framework.stub.inheritancea;",
            "class Sub extends org.checkerframework.framework.stub.inheritanceb.Middle {}",
            "class MyClass {",
            "  void myMethod(Sub.Inner x) {}",
            "}");
    assertMethod(
        jaif, "MyClass", "myMethod(Lorg/checkerframework/framework/stub/inheritanceb/I$Inner;)V");

    // A subclass in the package of Base inherits Base.Inner.
    jaif =
        convert(
            "package org.checkerframework.framework.stub.inheritancea;",
            "class Sub extends Base {}",
            "class MyClass {",
            "  void myMethod(Sub.Inner x) {}",
            "}");
    assertMethod(
        jaif,
        "MyClass",
        "myMethod(Lorg/checkerframework/framework/stub/inheritancea/Base$Inner;)V");
  }

  /**
   * A member type that an enclosing type inherits shadows a member type of the same name that an
   * outer type declares, and a single-type import.
   */
  @Test
  public void testInheritedMemberTypeShadowsOuterScope() throws Exception {
    String jaif =
        convert(
            "package p;",
            "import java.security.KeyStore.Entry;",
            "class Outer {",
            "  static class Entry {}",
            "  abstract static class C implements java.util.Map<String, String> {",
            "    abstract void m(Entry e);",
            "  }",
            "  void n(Entry e) {}",
            "}");
    assertMethod(jaif, "Outer$C", "m(Ljava/util/Map$Entry;)V");
    assertMethod(jaif, "Outer", "n(Lp/Outer$Entry;)V");

    jaif =
        convert(
            "package p;",
            "class Super {",
            "  static class Inner {}",
            "}",
            "class Outer {",
            "  static class Inner {}",
            "  static class C extends Super {",
            "    void m(Inner i) {}",
            "  }",
            "}");
    assertMethod(jaif, "Outer$C", "m(Lp/Super$Inner;)V");
  }

  /**
   * A package-private member type of a classpath supertype is not inherited along an inheritance
   * path that goes through a stub-declared type and leaves the member type's package.
   */
  @Test
  public void testInheritedMemberTypeIsAccessibleThroughStubSupertype() throws Exception {
    String jaif =
        convert(
            "package q;",
            "class Sub extends org.checkerframework.framework.stub.inheritancea.Middle",
            "    implements I {}",
            "public interface I { class Inner {} }",
            "class MyClass {",
            "  void myMethod(Sub.Inner x) {}",
            "}",
            "package org.checkerframework.framework.stub.inheritancea;",
            "public class Middle extends Base {}");
    assertMethod(jaif, "MyClass", "myMethod(Lq/I$Inner;)V");

    // Every class on the inheritance path is in the package of Base, so Base.Inner is inherited.
    jaif =
        convert(
            "package org.checkerframework.framework.stub.inheritancea;",
            "class Sub extends Middle {}",
            "class Middle extends Base {}",
            "class MyClass {",
            "  void myMethod(Sub.Inner x) {}",
            "}");
    assertMethod(
        jaif,
        "MyClass",
        "myMethod(Lorg/checkerframework/framework/stub/inheritancea/Base$Inner;)V");
  }

  /**
   * A package-private member type that a stub declaration of a supertype declares is not inherited
   * along an inheritance path that leaves the member type's package. The stub file omits the access
   * modifier of {@code Base.Inner}, which is package-private on the classpath.
   */
  @Test
  public void testStubMemberTypeIsInheritedOnlyInItsPackage() throws Exception {
    String jaif =
        convert(
            "package q;",
            "class Sub extends org.checkerframework.framework.stub.inheritancea.Middle",
            "    implements I {",
            "  void m(Inner x) {}",
            "}",
            "public interface I { class Inner {} }",
            "package org.checkerframework.framework.stub.inheritancea;",
            "public class Middle extends Base {}",
            "public class Base { static class Inner {} }");
    assertMethod(jaif, "Sub", "m(Lq/I$Inner;)V");

    // Every class on the inheritance path is in the package of Base, so Base.Inner is inherited.
    jaif =
        convert(
            "package org.checkerframework.framework.stub.inheritancea;",
            "class Sub extends Middle {",
            "  void m(Inner x) {}",
            "}",
            "class Middle extends Base {}",
            "public class Base { static class Inner {} }");
    assertMethod(jaif, "Sub", "m(Lorg/checkerframework/framework/stub/inheritancea/Base$Inner;)V");
  }

  /**
   * A stub file can omit the access modifier of a member type that is private on the classpath. The
   * member type is not inherited, so its simple name denotes a member type of an enclosing type.
   * {@code hiding.Middle.N} is private. {@code Outer.Sub} is in the package of {@code Middle}, so
   * that a package-private member type would be inherited.
   */
  @Test
  public void testStubMemberTypeThatIsPrivateOnClasspathIsNotInherited() throws Exception {
    String jaif =
        convert(
            "package org.checkerframework.framework.stub.hiding;",
            "class Outer {",
            "  static class N {}",
            "  static class Sub extends Middle {",
            "    void m(N x) {}",
            "  }",
            "}",
            "public class Middle extends Base { static class N {} }");
    assertMethod(jaif, "Outer$Sub", "m(Lorg/checkerframework/framework/stub/hiding/Outer$N;)V");
  }

  /**
   * A member type whose stub declaration omits its access modifier has the accessibility of its
   * classpath declaration.
   */
  @Test
  public void testStubMemberTypeOmittingAccessModifier() throws Exception {
    String jaif =
        convert(
            "package q;",
            "abstract class C extends java.util.AbstractMap {",
            "  void m(SimpleEntry x) {}",
            "}",
            "package java.util;",
            "public abstract class AbstractMap<K, V> implements Map<K, V> {",
            "  static class SimpleEntry<K, V> {}",
            "}");
    assertMethod(jaif, "C", "m(Ljava/util/AbstractMap$SimpleEntry;)V");
  }

  /**
   * A simple name denotes a member type that an enclosing type inherits, just as a name qualified
   * by the enclosing type does.
   */
  @Test
  public void testSimpleNameOfInheritedMemberType() throws Exception {
    String jaif =
        convert(
            "package q;",
            "class Sub extends p.Base {",
            "  void m(Inner x) {}",
            "  void n(Sub.Inner x) {}",
            "  class Nested {",
            "    void o(Inner x) {}",
            "  }",
            "}",
            "class Sub2 extends org.checkerframework.framework.stub.inheritanceb.Middle {",
            "  void m(Inner x) {}",
            "  void n(Inner.Missing x) {}",
            "}",
            "package p;",
            "public class Base {",
            "  public static class Inner {}",
            "}");
    assertMethod(jaif, "Sub", "m(Lp/Base$Inner;)V");
    assertMethod(jaif, "Sub", "n(Lp/Base$Inner;)V");
    assertMethod(jaif, "Sub$Nested", "o(Lp/Base$Inner;)V");
    assertMethod(jaif, "Sub2", "m(Lorg/checkerframework/framework/stub/inheritanceb/I$Inner;)V");
    assertMethod(
        jaif, "Sub2", "n(Lorg/checkerframework/framework/stub/inheritanceb/I$Inner$Missing;)V");
  }

  /**
   * An import on demand of a type makes available the member types that the type declares, but not
   * the ones that it inherits, as in javac. So an inherited member type does not shadow a type that
   * a later import on demand makes available. A qualified name whose first identifier names the
   * type can name an inherited member type.
   */
  @Test
  public void testOnDemandImportOfTypeOmitsInheritedMemberTypes() throws Exception {
    String jaif =
        convert(
            "package q;",
            "import p.Sub.*;",
            "import p.Sub2.*;",
            "import r.*;",
            "class C {",
            "  void m(N x) {}",
            "  void n(Inner x) {}",
            "  void o(p.Sub.N x) {}",
            "}",
            "package p;",
            "public class Base { public static class N {} }",
            "public class Sub extends Base {}",
            "public class Sub2 extends org.checkerframework.framework.stub.inheritanceb.Middle {}",
            "package r;",
            "public class N {}",
            "public class Inner {}");
    assertMethod(jaif, "C", "m(Lr/N;)V");
    assertMethod(jaif, "C", "n(Lr/Inner;)V");
    assertMethod(jaif, "C", "o(Lp/Base$N;)V");

    // A member type that the type declares is not available if it is inaccessible.
    jaif =
        convert(
            "package q;",
            "import p.Sub.*;",
            "class C {",
            "  void m(String x) {}",
            "}",
            "package p;",
            "public class Base { public static class String {} }",
            "public class Sub extends Base { private static class String {} }");
    assertMethod(jaif, "C", "m(Ljava/lang/String;)V");
  }

  /**
   * A name whose first identifier does not name a type of the current package is not a type of the
   * current package, even if the classpath has a top-level class whose name is the name with {@code
   * $} in place of {@code .}.
   */
  @Test
  public void testCurrentPackageClassWithDollarInName() throws Exception {
    String jaif =
        convert(
            "package org.checkerframework.framework.stub.dollar;",
            "import r.*;",
            "class C {",
            "  void m(Foo.Bar x) {}",
            "}",
            "package r;",
            "public class Foo {",
            "  public static class Bar {}",
            "}");
    assertMethod(jaif, "C", "m(Lr/Foo$Bar;)V");
  }

  /**
   * A private member type is not inherited, but it hides the member types of the same name in the
   * supertypes of the type that declares it.
   */
  @Test
  public void testPrivateMemberTypeHidesInheritedMemberType() throws Exception {
    String jaif =
        convert(
            "package p;",
            "class A { public static class N {} }",
            "class B extends A { private static class N {} }",
            "interface I { class N {} }",
            "class C extends B implements I {}",
            "class Use { void m(C.N n) {} }");
    assertMethod(jaif, "Use", "m(Lp/I$N;)V");

    jaif =
        convert(
            "package p;",
            "class C extends org.checkerframework.framework.stub.hiding.Middle",
            "    implements org.checkerframework.framework.stub.hiding.I {}",
            "class Use { void m(C.N n) {} }");
    assertMethod(jaif, "Use", "m(Lorg/checkerframework/framework/stub/hiding/I$N;)V");

    // The stub file declares the supertypes but omits their member types, which their classpath
    // counterparts declare.
    jaif =
        convert(
            "package org.checkerframework.framework.stub.hiding;",
            "class Base {}",
            "class Middle extends Base {}",
            "interface I {}",
            "class C extends Middle implements I {}",
            "class Use { void m(C.N n) {} }");
    assertMethod(jaif, "Use", "m(Lorg/checkerframework/framework/stub/hiding/I$N;)V");

    // The stub file declares Middle but omits its private member type, which its classpath
    // counterpart declares.  Base and I are on the classpath.
    jaif =
        convert(
            "package org.checkerframework.framework.stub.hiding;",
            "class Middle extends Base {}",
            "class C extends Middle implements I {}",
            "class Use { void m(C.N n) {} }");
    assertMethod(jaif, "Use", "m(Lorg/checkerframework/framework/stub/hiding/I$N;)V");

    // A private member type that the stub file declares hides a member type of a classpath
    // supertype.
    jaif =
        convert(
            "package org.checkerframework.framework.stub.hiding;",
            "class B extends Base { private static class N {} }",
            "interface I {}",
            "class C extends B implements I {}",
            "class Use { void m(C.N n) {} }");
    assertMethod(jaif, "Use", "m(Lorg/checkerframework/framework/stub/hiding/I$N;)V");

    // A private member type hides even in the class that declares it.
    jaif =
        convert(
            "package p;",
            "class C implements org.checkerframework.framework.stub.hiding.I {}",
            "class Use { void m(C.N.Q.M n) {} }");
    assertMethod(jaif, "Use", "m(Lorg/checkerframework/framework/stub/hiding/I$N$Q$M;)V");

    // A package-private member type in another package is not inherited, but it hides too.
    jaif =
        convert(
            "package p;",
            "class C extends org.checkerframework.framework.stub.hiding.PackagePrivateMiddle",
            "    implements org.checkerframework.framework.stub.hiding.I {}",
            "class Use { void m(C.N n) {} }");
    assertMethod(jaif, "Use", "m(Lorg/checkerframework/framework/stub/hiding/I$N;)V");
  }

  /**
   * A package-private member type is not inherited through a class in another package, even if the
   * class that seeks it is in the member type's package.
   */
  @Test
  public void testPackagePrivateMemberTypeNotInheritedThroughOtherPackage() throws Exception {
    // q.X is not on the classpath, so only the stub file declares it.  C inherits N from I, but not
    // the package-private PackagePrivateMiddle.N.
    String jaif =
        convert(
            "package org.checkerframework.framework.stub.hiding;",
            "class C extends q.X implements I {}",
            "class Use { void m(C.N n) {} }",
            "package q;",
            "public class X extends org.checkerframework.framework.stub.hiding.PackagePrivateMiddle {}");
    assertMethod(jaif, "Use", "m(Lorg/checkerframework/framework/stub/hiding/I$N;)V");
    assertNoMethod(
        jaif, "Use", "m(Lorg/checkerframework/framework/stub/hiding/PackagePrivateMiddle$N;)V");
  }

  /** A name can go through a private member type to the member types that it inherits. */
  @Test
  public void testMemberTypeOfPrivateMemberType() throws Exception {
    String jaif =
        convert(
            "package p;",
            "class C implements org.checkerframework.framework.stub.hiding.I {}",
            "class Use { void m(C.N.P.N n) {} }");
    assertMethod(jaif, "Use", "m(Lorg/checkerframework/framework/stub/hiding/Base$N;)V");
  }

  /**
   * A private member type that a supertype declares, in the stub file or in its classpath
   * counterpart, hides the member types of the same name in the supertypes of that supertype. So a
   * simple name in a subtype resolves to the member type that an enclosing type declares.
   */
  @Test
  public void testPrivateMemberTypeHidesInheritedMemberTypeFromOuterScope() throws Exception {
    // The stub file declares the private member type.
    String jaif =
        convert(
            "package org.checkerframework.framework.stub.hiding;",
            "class Outer {",
            "  static class N {}",
            "  static class S extends Base { private static class N {} }",
            "  static class C extends S {",
            "    void m(N n) {}",
            "  }",
            "}");
    assertMethod(jaif, "Outer$C", "m(Lorg/checkerframework/framework/stub/hiding/Outer$N;)V");

    // The classpath counterpart of Middle declares the private member type, which the stub file
    // omits.
    jaif =
        convert(
            "package org.checkerframework.framework.stub.hiding;",
            "class Base { static class N {} }",
            "class Middle extends Base {}",
            "class Outer {",
            "  static class N {}",
            "  static class C extends Middle {",
            "    void m(N n) {}",
            "  }",
            "}");
    assertMethod(jaif, "Outer$C", "m(Lorg/checkerframework/framework/stub/hiding/Outer$N;)V");
  }

  /**
   * A {@code $} in the name of a stub-declared supertype can be part of an identifier, rather than
   * a separator between a member type and its enclosing type.
   */
  @Test
  public void testInheritedMemberTypeOfPackageQualifiedSupertypeWithDollarInName()
      throws Exception {
    String jaif =
        convert(
            "package p;",
            "class Sub extends p.Base$Generated {}",
            "class DeepSub extends p.Base$Generated.Deep {}",
            "public class Base$Generated {",
            "  public static class Inner {}",
            "  public static class Deep {",
            "    public static class DeepInner {}",
            "  }",
            "}",
            "class MyClass {",
            "  void myMethod(Sub.Inner x) {}",
            "  void myOtherMethod(DeepSub.DeepInner x) {}",
            "}");
    assertMethod(jaif, "MyClass", "myMethod(Lp/Base$Generated$Inner;)V");
    assertMethod(jaif, "MyClass", "myOtherMethod(Lp/Base$Generated$Deep$DeepInner;)V");
  }

  /** Cyclic inheritance, which is illegal, does not make the converter recurse forever. */
  @Test
  public void testCyclicInheritance() throws Exception {
    String jaif =
        convert(
            "package p;",
            "class A extends B {}",
            "class B extends A {}",
            "class MyClass {",
            "  void myMethod(A.Missing x) {}",
            "}");
    assertMethod(jaif, "MyClass", "myMethod(Lp/A$Missing;)V");
  }

  /**
   * In a class body, a simple name resolves to a member type that the class inherits, which shadows
   * a type of the same name in the package.
   */
  @Test
  public void testSimpleNameOfInheritedMemberTypeInSamePackage() throws Exception {
    String jaif =
        convert(
            "package p;",
            "class Base {",
            "  static class Inner {}",
            "}",
            "class Inner {}",
            "class C extends Base {",
            "  void m(Inner x) {}",
            "  static class Nested {",
            "    void n(Inner x) {}",
            "  }",
            "}");
    assertMethod(jaif, "C", "m(Lp/Base$Inner;)V");
    // A member type that an enclosing class inherits is in scope in a nested class.
    assertMethod(jaif, "C$Nested", "n(Lp/Base$Inner;)V");
  }

  /** A type parameter shadows a member type that the class inherits. */
  @Test
  public void testTypeParameterShadowsInheritedMemberType() throws Exception {
    String jaif =
        convert(
            "package p;",
            "class Base {",
            "  static class T {}",
            "}",
            "class C<T extends Number> extends Base {",
            "  void m(T x) {}",
            "}");
    assertMethod(jaif, "C", "m(Ljava/lang/Number;)V");
  }

  /**
   * An import on demand of a class on the classpath does not make available a member type that the
   * class inherits. {@code javax.swing.JComponent} inherits the protected member type {@code
   * FlipBufferStrategy} from {@code java.awt.Component}, and {@code java.util.AbstractMap} inherits
   * {@code Entry} from {@code java.util.Map}.
   */
  @Test
  public void testOnDemandImportOfClasspathTypeOmitsInheritedMemberTypes() throws Exception {
    String jaif =
        convert(
            "package java.awt;",
            "import javax.swing.JComponent.*;",
            "import java.util.AbstractMap.*;",
            "import r.*;",
            "class Use {",
            "  void m(FlipBufferStrategy x) {}",
            "  void n(Entry e) {}",
            "  void o(SimpleEntry e) {}",
            "}",
            "package r;",
            "public class FlipBufferStrategy {}",
            "public class Entry {}");
    assertMethod(jaif, "Use", "m(Lr/FlipBufferStrategy;)V");
    assertMethod(jaif, "Use", "n(Lr/Entry;)V");
    assertMethod(jaif, "Use", "o(Ljava/util/AbstractMap$SimpleEntry;)V");
  }

  /**
   * Cyclic inheritance, which is illegal, does not make the converter remember a resolution that
   * the cycle cut short. While the converter seeks the inherited member types of {@code B}, it
   * resolves the supertype {@code p.B.M} of {@code A}, and the cycle stops the search of {@code B}
   * for {@code M} before it reaches {@code J.M}. A later resolution of {@code p.B.M} outside that
   * search finds {@code J.M}.
   */
  @Test
  public void testResolutionCutShortByCyclicInheritance() throws Exception {
    String jaif =
        convert(
            "package p;",
            "interface J {",
            "  interface M {}",
            "}",
            "interface A extends p.B.M, J {}",
            "class B implements A {",
            "  void myMethod(p.B.M x) {}",
            "}");
    assertMethod(jaif, "B", "myMethod(Lp/J$M;)V");
  }

  /**
   * Cyclic inheritance, which is illegal, does not make the converter reuse a result that a cycle
   * cut short in a search whose types in progress differ. While the converter seeks {@code R.N}
   * through {@code X}, it resolves the supertype {@code p.A.M} of {@code X}, and the cycle stops
   * the search of {@code A} for {@code M} at {@code X}, so it finds {@code I.M}. While the
   * converter then seeks {@code R.N} through {@code Y}, {@code X} is no longer in progress, so the
   * search of {@code A} for {@code M} reaches {@code X} and finds {@code J.M}, which declares
   * {@code N}.
   */
  @Test
  public void testCutShortSearchIsNotReusedInDifferentContext() throws Exception {
    String jaif =
        convert(
            "package p;",
            "interface I {",
            "  interface M {}",
            "}",
            "interface J {",
            "  interface M {",
            "    class N {}",
            "  }",
            "}",
            "interface X extends p.A.M, J {}",
            "interface A extends X, I {}",
            "interface Y extends p.A.M {}",
            "abstract class R implements X, Y {",
            "  void m(N x) {}",
            "}");
    assertMethod(jaif, "R", "m(Lp/J$M$N;)V");
  }

  /**
   * Cyclic inheritance, which is illegal, does not make the result of a search for an inherited
   * member type depend on the order of the converter's lookups. Every search of {@code B} for
   * {@code N} is cut short, because it resolves the supertype {@code p.B.M} of {@code A}, which
   * requires a search of {@code B}. The converter does not remember a result of such a search, so
   * the result for {@code B.N} is the same whether or not {@code p.B.M} was resolved earlier.
   */
  @Test
  public void testCutShortSearchIsNotCached() throws Exception {
    // `B.N` is resolved, then `p.B.M`, then `B.N` again.
    String jaif =
        convert(
            "package p;",
            "interface J {",
            "  interface M {",
            "    class N {}",
            "  }",
            "}",
            "interface A extends p.B.M, J {}",
            "class B implements A {",
            "  void first(B.N x) {}",
            "  void second(p.B.M x) {}",
            "  void third(B.N x) {}",
            "}");
    assertMethod(jaif, "B", "first(Lp/B$N;)V");
    assertMethod(jaif, "B", "second(Lp/J$M;)V");
    assertMethod(jaif, "B", "third(Lp/B$N;)V");

    // `p.B.M` is resolved first.
    jaif =
        convert(
            "package p;",
            "interface J {",
            "  interface M {",
            "    class N {}",
            "  }",
            "}",
            "interface A extends p.B.M, J {}",
            "class B implements A {",
            "  void second(p.B.M x) {}",
            "  void third(B.N x) {}",
            "}");
    assertMethod(jaif, "B", "third(Lp/B$N;)V");
  }

  /**
   * An import on demand does not make available an inaccessible member type, so the member type
   * does not shadow a type in {@code java.lang}.
   */
  @Test
  public void testOnDemandImportOfInaccessibleMemberType() throws Exception {
    String jaif =
        convert(
            "package q;",
            "import p.Outer.*;",
            "class C {",
            "  void m(String s) {}",
            "  void n(Integer i) {}",
            "  void o(Pub x) {}",
            "}",
            "package p;",
            "public class Outer {",
            "  private static class String {}",
            "  protected static class Integer {}",
            "  public static class Pub {}",
            "}");
    assertMethod(jaif, "C", "m(Ljava/lang/String;)V");
    // A protected member type is not accessible to an import in another package.
    assertMethod(jaif, "C", "n(Ljava/lang/Integer;)V");
    assertMethod(jaif, "C", "o(Lp/Outer$Pub;)V");

    // A package-private member type is accessible in its own package, but a private one is not.
    jaif =
        convert(
            "package p;",
            "import p.Outer.*;",
            "class C {",
            "  void m(String s) {}",
            "  void n(Integer i) {}",
            "}",
            "class Outer {",
            "  private static class String {}",
            "  static class Integer {}",
            "}");
    assertMethod(jaif, "C", "m(Ljava/lang/String;)V");
    assertMethod(jaif, "C", "n(Lp/Outer$Integer;)V");
  }

  /**
   * An import on demand of a type that the stub file does not declare does not import from an
   * unrelated stub type whose binary name is the guessed binary name of the imported type. Here,
   * the top-level type {@code p.Outer$Base} is not the member type {@code p.Outer.Base}, which
   * neither the stub file nor the classpath declares.
   */
  @Test
  public void testOnDemandImportOfUndeclaredMemberTypeAndDollarTopLevelType() throws Exception {
    String jaif =
        convert(
            "package q;",
            "import p.Outer.Base.*;",
            "import r.*;",
            "class C {",
            "  void m(Entry e) {}",
            "}",
            "package p;",
            "public class Outer {}",
            "public class Outer$Base {",
            "  public static class Entry {}",
            "}",
            "package r;",
            "public class Entry {}");
    assertMethod(jaif, "C", "m(Lr/Entry;)V");
  }

  /**
   * An import on demand of a member type of a member type makes available the member types that the
   * stub file declares in the imported type.
   */
  @Test
  public void testOnDemandImportOfNestedMemberType() throws Exception {
    String jaif =
        convert(
            "package q;",
            "import p.Outer.Base.*;",
            "import r.*;",
            "class C {",
            "  void m(Entry e) {}",
            "}",
            "package p;",
            "public class Outer {",
            "  public static class Base {",
            "    public static class Entry {}",
            "  }",
            "}",
            "package r;",
            "public class Entry {}");
    assertMethod(jaif, "C", "m(Lp/Outer$Base$Entry;)V");
  }

  /**
   * An import on demand must use the canonical name of a type (JLS 7.5.2), so an import whose name
   * passes through an inherited member type makes no type available. Here, {@code Sub} inherits
   * {@code Entry} from {@code Base}, so {@code p.Sub.Entry} is not a canonical name.
   */
  @Test
  public void testOnDemandImportOfInheritedMemberType() throws Exception {
    String jaif =
        convert(
            "package q;",
            "import p.Sub.Entry.*;",
            "import r.*;",
            "class C {",
            "  void m(N n) {}",
            "}",
            "package p;",
            "public class Base {",
            "  public static class Entry {",
            "    public static class N {}",
            "  }",
            "}",
            "public class Sub extends Base {}",
            "package r;",
            "public class N {}");
    assertMethod(jaif, "C", "m(Lr/N;)V");
  }

  /**
   * A qualified name can pass through a member type whose partial stub declaration omits its
   * superclass. Here, the class {@code Bridge}, which is only on the classpath, inherits {@code
   * Line2D.Float}. The stub declaration of {@code Line2D.Float} does not name its superclass {@code
   * Line2D}, from which it inherits {@code Line2D.Double}. An import on demand must use the
   * canonical name of a type (JLS 7.5.2), so one that uses such a name makes no type available.
   */
  @Test
  public void testOnDemandImportOfMemberTypeInheritedByPartialStubMemberType() throws Exception {
    String pkg = "org.checkerframework.framework.stub.partialstubmember";
    Path packageDir = testClassesDirectory(pkg);
    try {
      writeClassFiles(
          packageDir, pkg, "class Bridge extends java.awt.geom.Line2D.Float {}", "Bridge");
      String jaif =
          convert(
              "package q;",
              "import " + pkg + ".Sub.Float.Double.*;",
              "import r.*;",
              "class C {",
              "  void m(N n) {}",
              "  void o(" + pkg + ".Sub.Float.Double.N n) {}",
              "}",
              "package " + pkg + ";",
              "public class Sub extends Bridge {}",
              "package java.awt.geom;",
              "public class Line2D {",
              "  public static class Float {}",
              "  public static class Double {",
              "    public static class N {}",
              "  }",
              "}",
              "package r;",
              "public class N {}");
      assertMethod(jaif, "C", "m(Lr/N;)V");
      assertMethod(jaif, "C", "o(Ljava/awt/geom/Line2D$Double$N;)V");
    } finally {
      deleteRecursively(packageDir);
    }
  }

  /**
   * An import on demand of a package does not make available a top-level type of another package
   * that is package-private on the classpath, even if the stub file omits its access modifier, so
   * the top-level type does not shadow a type that a later import on demand makes available.
   */
  @Test
  public void testOnDemandImportOfInaccessibleTopLevelType() throws Exception {
    String jaif =
        convert(
            "package q;",
            "import java.util.*;",
            "import r.*;",
            "class C {",
            "  void m(RegularEnumSet.Extra x) {}",
            "  void n(RegularEnumSet x) {}",
            "}",
            "package java.util;",
            "class RegularEnumSet {",
            "  public static class Extra {}",
            "}",
            "package r;",
            "public class RegularEnumSet {",
            "  public static class Extra {}",
            "}");
    assertMethod(jaif, "C", "m(Lr/RegularEnumSet$Extra;)V");
    assertMethod(jaif, "C", "n(Lr/RegularEnumSet;)V");

    // An inaccessible type that only the classpath has does not shadow one either.
    jaif =
        convert(
            "package q;",
            "import java.util.*;",
            "import r.*;",
            "class C {",
            "  void n(RegularEnumSet x) {}",
            "}",
            "package r;",
            "public class RegularEnumSet {}");
    assertMethod(jaif, "C", "n(Lr/RegularEnumSet;)V");
  }

  /**
   * A stub file can omit the access modifier of a type. An import on demand in another package
   * makes available such a type that is not on the classpath.
   */
  @Test
  public void testOnDemandImportOfStubTypeWithoutAccessModifier() throws Exception {
    String jaif =
        convert(
            "package q;",
            "import p.*;",
            "import p.Outer.*;",
            "class C {",
            "  void m(Foo f) {}",
            "  void n(Inner i) {}",
            "}",
            "package p;",
            "class Foo {}",
            "class Outer {",
            "  static class Inner {}",
            "}");
    assertMethod(jaif, "C", "m(Lp/Foo;)V");
    assertMethod(jaif, "C", "n(Lp/Outer$Inner;)V");
  }

  /**
   * A stub file can omit the access modifier of a member type. An import on demand in another
   * package makes available such a member type if the classpath class with its binary name is not
   * that member type. The package-private top-level class {@code dollar.Outer$Inner} is not a
   * member type of {@code dollar.Outer}, which is not on the classpath, so the converter treats the
   * stub member type {@code Outer.Inner} as public, and a later import on demand does not supply
   * {@code Inner}.
   */
  @Test
  public void testOnDemandImportOfStubMemberTypeAndUnrelatedClasspathClass() throws Exception {
    String jaif =
        convert(
            "package q;",
            "import org.checkerframework.framework.stub.dollar.Outer.*;",
            "import r.*;",
            "class C {",
            "  void m(Inner x) {}",
            "}",
            "package org.checkerframework.framework.stub.dollar;",
            "public class Outer {",
            "  static class Inner {}",
            "}",
            "package r;",
            "public class Inner {}");
    assertMethod(jaif, "C", "m(Lorg/checkerframework/framework/stub/dollar/Outer$Inner;)V");
  }

  /**
   * A stub file can omit the access modifier of a member type of a member type. The package-private
   * class {@code dollar.Outer$Inner$Deep} is a member type of the top-level class {@code
   * dollar.Outer$Inner}, which is not the stub member type {@code Outer.Inner}. So the converter
   * treats the stub member type {@code Outer.Inner.Deep} as public, and a later import on demand
   * does not supply {@code Deep}.
   */
  @Test
  public void testOnDemandImportOfStubMemberTypeOfUnrelatedClasspathClass() throws Exception {
    String jaif =
        convert(
            "package q;",
            "import org.checkerframework.framework.stub.dollar.Outer.Inner.*;",
            "import r.*;",
            "class C {",
            "  void m(Deep x) {}",
            "}",
            "package org.checkerframework.framework.stub.dollar;",
            "public class Outer {",
            "  public static class Inner {",
            "    static class Deep {}",
            "  }",
            "}",
            "package r;",
            "public class Deep {}");
    assertMethod(jaif, "C", "m(Lorg/checkerframework/framework/stub/dollar/Outer$Inner$Deep;)V");
  }

  /**
   * A stub file can omit the access modifier of a top-level type whose name contains {@code $}. The
   * package-private class {@code dollar.Holder$Hidden} is a member type of {@code dollar.Holder},
   * not the stub top-level type {@code Holder$Hidden}. So the converter treats the stub top-level
   * type as public, and a later import on demand does not supply {@code Holder$Hidden}.
   */
  @Test
  public void testOnDemandImportOfStubTopLevelTypeAndClasspathMemberType() throws Exception {
    String jaif =
        convert(
            "package q;",
            "import org.checkerframework.framework.stub.dollar.*;",
            "import r.*;",
            "class C {",
            "  void m(Holder$Hidden x) {}",
            "}",
            "package org.checkerframework.framework.stub.dollar;",
            "class Holder$Hidden {}",
            "package r;",
            "public class Holder$Hidden {}");
    assertMethod(jaif, "C", "m(Lorg/checkerframework/framework/stub/dollar/Holder$Hidden;)V");
  }

  /**
   * A local class has no declaring class, but it is not top-level. The package-private class {@code
   * dollar.LocalHost$1Local} is a local class, not the stub top-level type {@code
   * LocalHost$1Local}. So the converter treats the stub top-level type as public, and a later
   * import on demand does not supply {@code LocalHost$1Local}.
   */
  @Test
  public void testOnDemandImportOfStubTopLevelTypeAndClasspathLocalClass() throws Exception {
    // The fixture is a local class with exactly the binary name that the stub file uses.  If it
    // were not, the converter would treat the stub type as public because it has no classpath
    // counterpart, and this test would pass without testing the rejection of a local class.
    Class<?> local =
        Class.forName(
            "org.checkerframework.framework.stub.dollar.LocalHost$1Local",
            false,
            ToIndexFileConverter.class.getClassLoader());
    Assert.assertTrue(local.isLocalClass());
    String jaif =
        convert(
            "package q;",
            "import org.checkerframework.framework.stub.dollar.*;",
            "import r.*;",
            "class C {",
            "  void m(LocalHost$1Local x) {}",
            "}",
            "package org.checkerframework.framework.stub.dollar;",
            "class LocalHost$1Local {}",
            "package r;",
            "public class LocalHost$1Local {}");
    assertMethod(jaif, "C", "m(Lorg/checkerframework/framework/stub/dollar/LocalHost$1Local;)V");
  }

  /**
   * An import on demand of a package does not make available a package-private top-level type of
   * the package that is on the classpath, so the type does not shadow a type that a later import on
   * demand makes available. {@code java.util.RegularEnumSet} is package-private.
   */
  @Test
  public void testOnDemandImportOfInaccessibleClasspathTopLevelType() throws Exception {
    String jaif =
        convert(
            "package q;",
            "import java.util.*;",
            "import p.*;",
            "class C {",
            "  void m(RegularEnumSet s) {}",
            "  void n(List x) {}",
            "}",
            "package p;",
            "public class RegularEnumSet {}");
    assertMethod(jaif, "C", "m(Lp/RegularEnumSet;)V");
    assertMethod(jaif, "C", "n(Ljava/util/List;)V");
  }

  /**
   * A member type that a type inherits from a supertype in another compilation unit of the stub
   * file is found.
   */
  @Test
  public void testInheritedMemberTypeFromOtherCompilationUnit() throws Exception {
    String jaif =
        convert(
            "package q;",
            "class Sub extends p.Base {}",
            "class MyClass {",
            "  void myMethod(Sub.Inner x) {}",
            "}",
            "package p;",
            "public class Base {",
            "  public static class Inner {}",
            "}");
    assertMethod(jaif, "MyClass", "myMethod(Lp/Base$Inner;)V");
  }

  /**
   * A {@code $} within the name of a supertype that the stub file declares is part of the name, not
   * a nesting separator, when a subtype in another package names an inherited member type by a
   * simple name.
   */
  @Test
  public void testInheritedMemberTypeOfSupertypeWithDollarInName() throws Exception {
    String jaif =
        convert(
            "package q;",
            "class Sub extends p.Base$Generated {",
            "  void m(Inner x) {}",
            "}",
            "package p;",
            "public class Base$Generated {",
            "  public static class Inner {}",
            "}");
    assertMethod(jaif, "Sub", "m(Lp/Base$Generated$Inner;)V");
  }

  /**
   * The converter resolves the supertype of a supertype in another compilation unit of the stub
   * file using that compilation unit's package, not that of the subtype's compilation unit. No
   * import imports either {@code Parent}, and a different compilation unit than that of {@code
   * Base} declares {@code p.Parent}, so only the package determines which {@code Parent} {@code
   * Base} extends.
   */
  @Test
  public void testSupertypeOfSupertypeUsesItsCompilationUnitsPackage() throws Exception {
    String jaif =
        convert(
            "package q;",
            "class Parent {",
            "  static class Inner {}",
            "}",
            "class Sub extends p.Base {",
            "  void m(Sub.Inner x) {}",
            "}",
            "package p;",
            "public class Base extends Parent {}",
            "package p;",
            "public class Parent {",
            "  public static class Inner {}",
            "}");
    assertMethod(jaif, "Sub", "m(Lp/Parent$Inner;)V");
  }

  /**
   * The converter resolves the supertype of a supertype in another compilation unit of the stub
   * file using the stub file's imports. The stub parser gives every compilation unit all of the
   * stub file's imports, so the import of {@code r.Parent}, though written in the compilation unit
   * of {@code Base}, applies throughout the stub file.
   */
  @Test
  public void testSupertypeOfSupertypeUsesStubFileImports() throws Exception {
    String jaif =
        convert(
            "package q;",
            "class Parent {",
            "  static class Inner {}",
            "}",
            "class Sub extends p.Base {",
            "  void m(Sub.Inner x) {}",
            "}",
            "package p;",
            "import r.Parent;",
            "public class Base extends Parent {}",
            "package r;",
            "public class Parent {",
            "  public static class Inner {}",
            "}");
    assertMethod(jaif, "Sub", "m(Lr/Parent$Inner;)V");
  }

  /**
   * A package-private member type of a supertype in another package is not inherited, so it does
   * not hide a member type of a later supertype. A member type of an interface is implicitly
   * public, so it is inherited from another package. The stub file omits the access modifier of
   * {@code HashMap.Node}, which is package-private on the classpath.
   */
  @Test
  public void testInaccessibleInheritedMemberTypeOfStubSupertype() throws Exception {
    String jaif =
        convert(
            "package q;",
            "abstract class C extends java.util.HashMap implements I {",
            "  void m(C.Node x) {}",
            "}",
            "interface I {",
            "  class Node {}",
            "}",
            "class D implements p.J {",
            "  void m(D.JInner x) {}",
            "}",
            "abstract class E extends java.util.HashMap {",
            "  void m(E.Node x) {}",
            "}",
            "package java.util;",
            "public class HashMap<K, V> {",
            "  static class Node<K, V> {}",
            "}",
            "package p;",
            "public interface J {",
            "  class JInner {}",
            "}");
    assertMethod(jaif, "C", "m(Lq/I$Node;)V");
    assertMethod(jaif, "D", "m(Lp/J$JInner;)V");
    // `E` inherits no member type `Node`, so `Node` is not resolved to `java.util.HashMap.Node`.
    assertMethod(jaif, "E", "m(Lq/E$Node;)V");
  }

  /**
   * A stub file can omit the access modifier of a member type. A member type that is not on the
   * classpath and whose stub declaration omits its access modifier is inherited by a subtype in
   * another package.
   */
  @Test
  public void testStubMemberTypeWithoutAccessModifierIsInherited() throws Exception {
    String jaif =
        convert(
            "package q;",
            "class C extends p.Base {",
            "  void m(C.Inner x) {}",
            "}",
            "package p;",
            "public class Base {",
            "  static class Inner {}",
            "}");
    assertMethod(jaif, "C", "m(Lp/Base$Inner;)V");
  }

  /**
   * A member type that the classpath class with the binary name of a stub declaration declares
   * shadows a type of the same name in an enclosing scope (JLS 6.4.1), even if the member type
   * cannot be loaded because its superclass is not on the classpath.
   */
  @Test
  public void testUnloadableClasspathMemberTypeShadowsTopLevelType() throws Exception {
    String pkg = "org.checkerframework.framework.stub.unloadable";
    Path packageDir = testClassesDirectory(pkg);
    try {
      writeClassFiles(
          packageDir,
          pkg,
          "class Missing {} class C { static class N extends Missing { static class X {} } }",
          "C",
          "C$N");
      String jaif =
          convert(
              "package " + pkg + ";",
              "class N {}",
              "class C {",
              "  void m(N x) {}",
              "  void n(N.X y) {}",
              "}");
      assertMethod(jaif, "C", "m(Lorg/checkerframework/framework/stub/unloadable/C$N;)V");
      assertMethod(jaif, "C", "n(Lorg/checkerframework/framework/stub/unloadable/C$N$X;)V");
    } finally {
      deleteRecursively(packageDir);
    }
  }

  /**
   * A member type that the classpath counterpart of a stub type declares but that cannot be loaded
   * is not absent, so a later import on demand does not supply a name that might denote it. The
   * classpath class {@code C} declares {@code N}, which cannot be loaded because its superclass is
   * not on the classpath, and the stub declaration of {@code C} omits {@code N}. Via {@code import
   * pkg.*;} and then {@code import r.*;}, the name {@code C.N} must not denote {@code r.C.N}. As a
   * control, when the classpath class {@code C} declares no {@code N}, the later import does supply
   * {@code r.C.N}.
   */
  @Test
  public void testOnDemandImportOfStubTypeWithUnloadableClasspathMemberType() throws Exception {
    String pkg = "org.checkerframework.framework.stub.ondemandunloadable";
    Path packageDir = testClassesDirectory(pkg);
    try {
      writeClassFiles(
          packageDir,
          pkg,
          "class Missing {} class C { static class N extends Missing {} }",
          "C",
          "C$N");
      String jaif = convertOnDemandImportOfUnloadableMemberType(pkg);
      assertNoMethod(jaif, "D", "m(Lr/C$N;)V");
      // The name denotes the unloadable member type.  The class file of `C` lists `N`, so its
      // binary name is known.
      assertMethod(jaif, "D", "m(L" + pkg.replace('.', '/') + "/C$N;)V");
    } finally {
      deleteRecursively(packageDir);
    }

    // The class loader caches the classes that it loads, so the control uses another package.
    String controlPkg = "org.checkerframework.framework.stub.ondemandabsent";
    Path controlPackageDir = testClassesDirectory(controlPkg);
    try {
      writeClassFiles(controlPackageDir, controlPkg, "class C {}", "C");
      String jaif = convertOnDemandImportOfUnloadableMemberType(controlPkg);
      assertMethod(jaif, "D", "m(Lr/C$N;)V");
    } finally {
      deleteRecursively(controlPackageDir);
    }
  }

  /**
   * A qualified name whose prefix names a classpath member type that the stub file omits still
   * finds a member type that only a stub declaration of a supertype of that member type declares.
   * The classpath class {@code Holder} declares {@code Mid}, which extends {@code Base}. The stub
   * file omits {@code Mid}, and declares {@code Extra} only in its declaration of {@code Base}, so
   * {@code Holder.Mid.Extra} names {@code Base.Extra}. If the stub file declares {@code Extra} as
   * private, then {@code Mid} does not inherit it, and the name is not resolved to it.
   */
  @Test
  public void testQualifiedNameViaOmittedClasspathMemberTypeFindsStubOnlyMemberType()
      throws Exception {
    String pkg = "org.checkerframework.framework.stub.omittedmemberstubsuper";
    Path packageDir = testClassesDirectory(pkg);
    try {
      writeClassFiles(
          packageDir,
          pkg,
          "class Base {} class Holder { static class Mid extends Base {} }",
          "Base",
          "Holder",
          "Holder$Mid");
      String pkgPath = pkg.replace('.', '/');
      String jaif =
          convert(
              "package " + pkg + ";",
              "class Holder {}",
              "class Base {",
              "  static class Extra {}",
              "}",
              "class C {",
              "  void m(Holder.Mid.Extra x) {}",
              "}");
      assertMethod(jaif, "C", "m(L" + pkgPath + "/Base$Extra;)V");

      jaif =
          convert(
              "package " + pkg + ";",
              "class Holder {}",
              "class Base {",
              "  private static class Extra {}",
              "}",
              "class C {",
              "  void m(Holder.Mid.Extra x) {}",
              "}");
      assertNoMethod(jaif, "C", "m(L" + pkgPath + "/Base$Extra;)V");
      assertMethod(jaif, "C", "m(L" + pkgPath + "/Holder$Mid$Extra;)V");
    } finally {
      deleteRecursively(packageDir);
    }
  }

  /**
   * A supertype that a qualified name denotes via a classpath member type that the stub file omits
   * is the type that the stub-aware search finds, even if a search of the classpath alone finds a
   * class with a different binary name. The classpath class {@code Holder.Mid} extends {@code
   * Base}, which extends {@code Outer.Ancestor}, which declares {@code Extra}. The stub file omits
   * {@code Mid}, and its declaration of {@code Base} declares {@code Extra}, which declares {@code
   * Y}. So the supertype {@code Holder.Mid.Extra} of {@code C} is {@code Base.Extra}, not {@code
   * Outer.Ancestor.Extra}, and {@code Y}, written in the body of {@code C}, names {@code
   * Base.Extra.Y}.
   */
  @Test
  public void testSupertypeViaOmittedClasspathMemberTypeIsStubOnlyMemberType() throws Exception {
    String pkg = "org.checkerframework.framework.stub.omittedmemberstubonlysupertype";
    Path packageDir = testClassesDirectory(pkg);
    try {
      writeClassFiles(
          packageDir,
          pkg,
          "class Outer { static class Ancestor { static class Extra {} } }"
              + " class Base extends Outer.Ancestor {}"
              + " class Holder { static class Mid extends Base {} }",
          "Outer",
          "Outer$Ancestor",
          "Outer$Ancestor$Extra",
          "Base",
          "Holder",
          "Holder$Mid");
      String jaif =
          convert(
              "package " + pkg + ";",
              "class Holder {}",
              "class Base extends Outer.Ancestor {",
              "  static class Extra {",
              "    static class Y {}",
              "  }",
              "}",
              "class C extends Holder.Mid.Extra {",
              "  void m(Y x) {}",
              "}");
      assertMethod(jaif, "C", "m(L" + pkg.replace('.', '/') + "/Base$Extra$Y;)V");
    } finally {
      deleteRecursively(packageDir);
    }
  }

  /**
   * A guessed binary name does not confirm a type that an import on demand of a classpath class
   * makes available. Via {@code import java.util.*;}, {@code AbstractMap.N} would name a member
   * type {@code N} of {@code java.util.AbstractMap}, which declares and inherits none. The stub
   * file's unrelated top-level class {@code java.util.AbstractMap$N} has the guessed binary name,
   * but it is not that member type, so the later {@code import r.*;} supplies {@code
   * AbstractMap.N}.
   */
  @Test
  public void testGuessedMemberOfImportedClasspathTypeDoesNotMatchUnrelatedStubType()
      throws Exception {
    String jaif =
        convert(
            "package q;",
            "import java.util.*;",
            "import r.*;",
            "class C {",
            "  void m(AbstractMap.N x) {}",
            "}",
            "package java.util;",
            "public class AbstractMap$N {}",
            "package r;",
            "public class AbstractMap {",
            "  public static class N {}",
            "}");
    assertMethod(jaif, "C", "m(Lr/AbstractMap$N;)V");
  }

  /**
   * Converts a stub file in which {@code C.N} is written via {@code import pkg.*;} and then {@code
   * import r.*;}, for {@link #testOnDemandImportOfStubTypeWithUnloadableClasspathMemberType}.
   *
   * @param pkg the package of the classpath class {@code C}
   * @return the JAIF that the conversion produces
   */
  private static String convertOnDemandImportOfUnloadableMemberType(String pkg) throws Exception {
    return convert(
        "package q;",
        "import " + pkg + ".*;",
        "import r.*;",
        "class D {",
        "  void m(C.N x) {}",
        "}",
        "package " + pkg + ";",
        "public class C {}",
        "package r;",
        "public class C {",
        "  public static class N {}",
        "}");
  }

  /**
   * An unloadable class whose binary name is that of a member type of a classpath class, but that
   * the class does not declare, does not hide a member type that the class inherits. The classpath
   * class {@code Sub} inherits {@code Base.N}. The unrelated top-level class {@code Sub$N} cannot
   * be loaded, because its superclass is not on the classpath.
   */
  @Test
  public void testUnloadableUnrelatedClassDoesNotHideInheritedMemberType() throws Exception {
    String pkg = "org.checkerframework.framework.stub.unloadableunrelated";
    Path packageDir = testClassesDirectory(pkg);
    try {
      writeClassFiles(
          packageDir,
          pkg,
          "class Missing {} class Base { static class N {} } class Sub extends Base {}"
              + " class Sub$N extends Missing {}",
          "Base",
          "Base$N",
          "Sub",
          "Sub$N");
      String jaif =
          convert(
              "package " + pkg + ";", //
              "class C extends Sub {",
              "  void m(N x) {}",
              "}");
      assertMethod(
          jaif, "C", "m(Lorg/checkerframework/framework/stub/unloadableunrelated/Base$N;)V");
    } finally {
      deleteRecursively(packageDir);
    }
  }

  /**
   * An unloadable class whose binary name is that of a member type that the stub file declares, but
   * that the classpath counterpart of the member type's enclosing type does not declare, does not
   * hide a member type that the stub member type inherits. The stub file declares {@code
   * Outer.Inner}, which implements {@code I}, which declares {@code N}. The classpath class {@code
   * Outer} declares no member type {@code Inner}, and the unrelated top-level class {@code
   * Outer$Inner} cannot be loaded, because its superclass is not on the classpath.
   */
  @Test
  public void testUnloadableUnrelatedClassDoesNotHideStubMemberTypeInheritedMemberType()
      throws Exception {
    String pkg = "org.checkerframework.framework.stub.unloadableunrelatedstub";
    Path packageDir = testClassesDirectory(pkg);
    try {
      writeClassFiles(
          packageDir,
          pkg,
          "class Missing {} class Outer {} class Outer$Inner extends Missing {}"
              + " interface I { class N {} }",
          "Outer",
          "Outer$Inner",
          "I",
          "I$N");
      String jaif =
          convert(
              "package " + pkg + ";",
              "class Outer {",
              "  static class Inner implements I {",
              "    void m(N x) {}",
              "  }",
              "}");
      assertMethod(
          jaif,
          "Outer$Inner",
          "m(Lorg/checkerframework/framework/stub/unloadableunrelatedstub/I$N;)V");
    } finally {
      deleteRecursively(packageDir);
    }
  }

  /**
   * A stub type that merely has a binary name that an import on demand guesses does not confirm the
   * guess. The classpath interface {@code Outer} declares {@code Holder}, which declares no {@code
   * N}. Via {@code import pkg.Outer.*;}, the guess for {@code Holder.N} is {@code Outer$Holder$N},
   * which is the binary name of an unrelated top-level stub class. So the later import {@code
   * import r.*;} supplies {@code r.Holder.N}.
   */
  @Test
  public void testOnDemandImportGuessNotConfirmedByUnrelatedStubType() throws Exception {
    String pkg = "org.checkerframework.framework.stub.ondemandguessunrelatedstub";
    Path packageDir = testClassesDirectory(pkg);
    try {
      writeClassFiles(
          packageDir, pkg, "interface Outer { class Holder {} }", "Outer", "Outer$Holder");
      String jaif =
          convert(
              "package q;",
              "import " + pkg + ".Outer.*;",
              "import r.*;",
              "class D {",
              "  void m(Holder.N x) {}",
              "}",
              "package " + pkg + ";",
              "class Outer$Holder$N {}",
              "package r;",
              "public class Holder {",
              "  public static class N {}",
              "}");
      assertNoMethod(jaif, "D", "m(L" + pkg.replace('.', '/') + "/Outer$Holder$N;)V");
      assertMethod(jaif, "D", "m(Lr/Holder$N;)V");
    } finally {
      deleteRecursively(packageDir);
    }
  }

  /**
   * A supertype name that crosses an omitted classpath member type keeps the stub declaration that
   * a search consulting the stub file finds, even if a search of the classpath alone reaches an
   * unrelated class. The stub declaration of {@code Top} omits its classpath member type {@code
   * Holder}, whose member type {@code Mid} extends {@code Base}. The stub declaration of {@code
   * Base} declares {@code Extra}, so the supertype {@code Holder.Mid.Extra} of {@code Top.C}
   * denotes {@code Base.Extra}, whose member type {@code Target} the name {@code Target}, written
   * in the body of {@code C}, denotes. On the classpath, {@code Base} declares no {@code Extra},
   * but it inherits {@code Outer.Anc.Extra}.
   */
  @Test
  public void testSupertypeViaOmittedClasspathMemberTypeKeepsStubMemberType() throws Exception {
    String pkg = "org.checkerframework.framework.stub.omittedmemberstubsupertype";
    Path packageDir = testClassesDirectory(pkg);
    try {
      writeClassFiles(
          packageDir,
          pkg,
          "class Outer { static class Anc { static class Extra {} } }"
              + " class Base extends Outer.Anc {}"
              + " class Top { static class Holder { static class Mid extends Base {} } }",
          "Outer",
          "Outer$Anc",
          "Outer$Anc$Extra",
          "Base",
          "Top",
          "Top$Holder",
          "Top$Holder$Mid");
      String jaif =
          convert(
              "package " + pkg + ";",
              "class Base {",
              "  static class Extra {",
              "    class Target {}",
              "  }",
              "}",
              "class Top {",
              "  class C extends Holder.Mid.Extra {",
              "    void m(Target x) {}",
              "  }",
              "}");
      assertMethod(jaif, "Top$C", "m(L" + pkg.replace('.', '/') + "/Base$Extra$Target;)V");
    } finally {
      deleteRecursively(packageDir);
    }
  }

  /**
   * Returns the directory for {@code pkg} within the directory that holds this test's class files.
   * That directory is on the classpath that {@link ToIndexFileConverter} loads classes from. If
   * this test's class files are not in a directory, this method makes JUnit skip the test.
   *
   * @param pkg a package name, such as {@code "p.q"}
   * @return the directory for {@code pkg} within the directory that holds this test's class files
   */
  private static Path testClassesDirectory(String pkg) throws Exception {
    Path classesRoot =
        Paths.get(
            ToIndexFileConverterTest.class
                .getProtectionDomain()
                .getCodeSource()
                .getLocation()
                .toURI());
    Assume.assumeTrue("test classes are not in a directory", Files.isDirectory(classesRoot));
    Path packageDir = classesRoot.resolve(pkg.replace('.', '/'));
    // The test deletes the directory when it finishes, so it must not hold files that the test did
    // not create.
    Assert.assertFalse(
        "fixture directory " + packageDir + " already exists; delete it and rerun the test",
        Files.exists(packageDir));
    return packageDir;
  }

  /**
   * Compiles {@code classDeclarations} in package {@code pkg}, and copies some of the resulting
   * class files to {@code packageDir}. Omitting a class file makes the classes that depend on it
   * unloadable.
   *
   * @param packageDir the directory for {@code pkg} on the classpath, as {@link
   *     #testClassesDirectory} returns it
   * @param pkg a package name, such as {@code "p.q"}
   * @param classDeclarations the declarations of top-level classes, at most one of them public,
   *     such as {@code "class A {} class B extends A {}"}
   * @param classNames the binary names, without the package, of the class files to copy, such as
   *     {@code "C$N"}
   */
  private static void writeClassFiles(
      Path packageDir, String pkg, String classDeclarations, String... classNames)
      throws Exception {
    Path workDir = Files.createTempDirectory("ToIndexFileConverterTest");
    try {
      Path sourceFile = workDir.resolve(sourceFileName(classDeclarations));
      Files.writeString(sourceFile, "package " + pkg + "; " + classDeclarations);
      JavaCompiler compiler = ToolProvider.getSystemJavaCompiler();
      Assert.assertNotNull("No Java compiler is available; run these tests on a JDK.", compiler);
      try (StandardJavaFileManager fileManager =
          compiler.getStandardFileManager(null, null, null)) {
        boolean compiled =
            compiler
                .getTask(
                    null,
                    fileManager,
                    null,
                    Arrays.asList("-d", workDir.toString()),
                    null,
                    fileManager.getJavaFileObjects(sourceFile))
                .call();
        Assert.assertTrue("compilation failed", compiled);
      }
      // javac writes each class file to the directory of its package, within `workDir`.
      Path compiledDir = workDir.resolve(pkg.replace('.', '/'));
      Files.createDirectories(packageDir);
      for (String className : classNames) {
        // Do not replace a class file that is already present.
        Files.copy(
            compiledDir.resolve(className + ".class"), packageDir.resolve(className + ".class"));
      }
    } finally {
      deleteRecursively(workDir);
    }
  }

  /** Matches the start of the declaration of a public class, and captures its name. */
  private static final Pattern PUBLIC_CLASS_DECLARATION =
      Pattern.compile(
          "\\bpublic\\s+(?:(?:abstract|final)\\s+)*(?:class|interface|enum|record)\\s+([\\w$]+)");

  /**
   * Returns the name of a source file in which javac accepts the given top-level class
   * declarations: the name of the public top-level class, if there is one, followed by {@code
   * .java}. javac requires a public top-level class to be declared in a file of that name. A
   * declaration within a comment is ignored.
   *
   * @param classDeclarations the declarations of top-level classes, at most one of them public, and
   *     containing no string or character literal
   * @return the name of a source file for {@code classDeclarations}
   */
  private static String sourceFileName(String classDeclarations) {
    // Replace each comment by a space, so that a declaration within it is not matched.
    classDeclarations = classDeclarations.replaceAll("(?s)/\\*.*?\\*/|//[^\\n]*", " ");
    Matcher matcher = PUBLIC_CLASS_DECLARATION.matcher(classDeclarations);
    // The nesting depth of braces at index `scanned` of `classDeclarations`.
    int depth = 0;
    int scanned = 0;
    while (matcher.find()) {
      for (; scanned < matcher.start(); scanned++) {
        char c = classDeclarations.charAt(scanned);
        if (c == '{') {
          depth++;
        } else if (c == '}') {
          depth--;
        }
      }
      if (depth == 0) {
        return matcher.group(1) + ".java";
      }
    }
    return "Source.java";
  }

  /**
   * Deletes {@code path} and, if it is a directory, everything in it. Does nothing if {@code path}
   * does not exist.
   *
   * @param path a file or directory
   */
  private static void deleteRecursively(Path path) throws IOException {
    if (!Files.exists(path)) {
      return;
    }
    try (Stream<Path> paths = Files.walk(path)) {
      for (Path p : (Iterable<Path>) paths.sorted(Comparator.reverseOrder())::iterator) {
        Files.delete(p);
      }
    }
  }

  /**
   * A stub member type that omits its access modifier is inherited as on the classpath only if the
   * classpath class with its binary name is that member type. The package-private top-level class
   * {@code dollar.Outer$Inner} is not a member type of {@code dollar.Outer}, which is not on the
   * classpath, so the stub member type {@code Outer.Inner} is treated as public.
   */
  @Test
  public void testStubMemberTypeWithoutAccessModifierAndUnrelatedClasspathClass() throws Exception {
    String jaif =
        convert(
            "package q;",
            "abstract class C extends org.checkerframework.framework.stub.dollar.Outer {",
            "  void m(Inner x) {}",
            "}",
            "package org.checkerframework.framework.stub.dollar;",
            "public class Outer {",
            "  static class Inner {}",
            "}");
    assertMethod(jaif, "C", "m(Lorg/checkerframework/framework/stub/dollar/Outer$Inner;)V");
  }

  /**
   * A stub member type that omits its access modifier is inherited as on the classpath only if the
   * classpath class with its binary name is a member type of the classpath counterpart of the stub
   * member type's declaring type. The package-private class {@code dollar.Outer$Inner$Deep} is a
   * member type of the top-level class {@code dollar.Outer$Inner}, which is not the stub member
   * type {@code Outer.Inner}. So the stub member type {@code Outer.Inner.Deep} is treated as public
   * and is inherited by {@code C} in another package, and a later import on demand does not supply
   * {@code Deep}.
   */
  @Test
  public void testStubMemberTypeWithoutAccessModifierAndMemberOfUnrelatedClasspathClass()
      throws Exception {
    String jaif =
        convert(
            "package q;",
            "import r.*;",
            "abstract class C extends org.checkerframework.framework.stub.dollar.Outer.Inner {",
            "  void m(Deep x) {}",
            "}",
            "package org.checkerframework.framework.stub.dollar;",
            "public class Outer {",
            "  public static class Inner {",
            "    static class Deep {}",
            "  }",
            "}",
            "package r;",
            "public class Deep {}");
    assertMethod(jaif, "C", "m(Lorg/checkerframework/framework/stub/dollar/Outer$Inner$Deep;)V");
  }

  /**
   * A package-private member type that a supertype inherits within its own package is not inherited
   * by a subtype in another package, so the search continues to a member type, of a later
   * supertype, that the subtype does inherit. Within the package, the package-private member type
   * is inherited. The searches of {@code LinkedHashMap} for {@code C} and for {@code F} differ only
   * in whether the subtypes along the inheritance path are all in one package.
   */
  @Test
  public void testInaccessibleMemberTypeInheritedThroughIntermediateStubSupertype()
      throws Exception {
    String jaif =
        convert(
            "package q;",
            "public interface I {",
            "  class Node {}",
            "}",
            "abstract class C extends java.util.LinkedHashMap {",
            "  void m(C.Node x) {}",
            "}",
            "package java.util;",
            "public class HashMap<K, V> {",
            "  static class Node<K, V> {}",
            "}",
            "public class LinkedHashMap<K, V> extends HashMap<K, V> implements q.I {}",
            "abstract class F extends LinkedHashMap {",
            "  void m(F.Node x) {}",
            "}");
    assertMethod(jaif, "C", "m(Lq/I$Node;)V");
    assertMethod(jaif, "F", "m(Ljava/util/HashMap$Node;)V");
  }

  /**
   * If a later identifier of a name names no member type of the type that an import on demand of a
   * class on the classpath makes available, then a later import on demand can supply the name.
   */
  @Test
  public void testOnDemandImportOfClasspathTypeWithUnresolvableMemberType() throws Exception {
    String jaif =
        convert(
            "package q;",
            "import java.util.AbstractMap.*;",
            "import r.*;",
            "class C {",
            "  void m(SimpleEntry.X x) {}",
            "}",
            "package r;",
            "public class SimpleEntry { public static class X {} }");
    assertMethod(jaif, "C", "m(Lr/SimpleEntry$X;)V");
  }

  /**
   * The converter treats a class on the classpath that the class loader refuses to load as absent.
   * The class loader refuses to load the class {@code java.Prohibited}, because its package name
   * begins with {@code java}, so a later import on demand supplies {@code Prohibited}.
   */
  @Test
  public void testOnDemandImportOfClassThatClassLoaderRefuses() throws Exception {
    // The class file of `java.Prohibited` is on the classpath, and the converter's class loader
    // refuses it.  If the class file were missing instead, the test would not exercise the refusal.
    Assert.assertThrows(
        SecurityException.class,
        () -> Class.forName("java.Prohibited", false, ToIndexFileConverter.class.getClassLoader()));
    String jaif =
        convert(
            "package q;",
            "import java.*;",
            "import r.*;",
            "class C {",
            "  void m(Prohibited x) {}",
            "}",
            "package r;",
            "public class Prohibited {}");
    assertMethod(jaif, "C", "m(Lr/Prohibited;)V");
  }

  /**
   * Converts a stub file in which an import on demand {@code import pkg.Base.*;} precedes {@code
   * import r.*;}, and the stub file declares {@code Base} with a member type {@code N} that has no
   * access modifier. Each test that calls this method writes, to package {@code pkg} on the
   * classpath, a class {@code Base} that declares a private member type {@code N}.
   *
   * @param pkg the package of {@code Base}
   * @return the JAIF for the stub file, which contains a method {@code m} of class {@code C} whose
   *     parameter type is {@code N}
   */
  private static String convertOnDemandImportOfMemberTypeN(String pkg) throws Exception {
    return convert(
        "package q;",
        "import " + pkg + ".Base.*;",
        "import r.*;",
        "class C {",
        "  void m(N x) {}",
        "}",
        "package " + pkg + ";",
        "public class Base {",
        "  static class N {}",
        "}",
        "package r;",
        "public class N {}");
  }

  /**
   * A stub member type without an access modifier has the access modifier of its classpath
   * counterpart. The classpath class {@code Base} declares a private member type {@code N}, so an
   * import on demand of {@code Base}'s member types does not supply {@code N}, and a later import
   * on demand does. This test is the control for {@link
   * #testOnDemandImportOfStubMemberTypeWithTooNewDeclaringClass}, {@link
   * #testOnDemandImportOfStubMemberTypeWithTooNewClasspathClass}, {@link
   * #testOnDemandImportOfStubMemberTypeWithCircularClasspathClass}, and {@link
   * #testOnDemandImportOfStubMemberTypeWithMisnamedClasspathClass}.
   */
  @Test
  public void testOnDemandImportOfStubMemberTypeWithPrivateClasspathClass() throws Exception {
    String pkg = "org.checkerframework.framework.stub.privatecounterpart";
    Path packageDir = testClassesDirectory(pkg);
    try {
      writeClassFiles(
          packageDir, pkg, "class Base { private static class N {} }", "Base", "Base$N");
      String jaif = convertOnDemandImportOfMemberTypeN(pkg);
      assertMethod(jaif, "C", "m(Lr/N;)V");
    } finally {
      deleteRecursively(packageDir);
    }
  }

  /**
   * The converter treats the classpath counterpart of a stub member type as unavailable if the
   * class file of its declaring class is too new for this JVM, and so treats the stub member type,
   * which has no access modifier, as public.
   */
  @Test
  public void testOnDemandImportOfStubMemberTypeWithTooNewDeclaringClass() throws Exception {
    String pkg = "org.checkerframework.framework.stub.toonewdeclaring";
    Path packageDir = testClassesDirectory(pkg);
    try {
      writeClassFiles(
          packageDir, pkg, "class Base { private static class N {} }", "Base", "Base$N");
      makeClassFileVersionUnsupported(packageDir.resolve("Base.class"));
      String jaif = convertOnDemandImportOfMemberTypeN(pkg);
      assertMethod(jaif, "C", "m(L" + pkg.replace('.', '/') + "/Base$N;)V");
    } finally {
      deleteRecursively(packageDir);
    }
  }

  /**
   * If the class file of the classpath counterpart of a stub member type is too new for this JVM,
   * then a stub member type that has no access modifier has the access modifier that the class file
   * of its declaring class lists. The classpath class {@code Base} declares {@code N} as private,
   * so a later import on demand supplies {@code N}.
   */
  @Test
  public void testOnDemandImportOfStubMemberTypeWithTooNewClasspathClass() throws Exception {
    String pkg = "org.checkerframework.framework.stub.toonewmember";
    Path packageDir = testClassesDirectory(pkg);
    try {
      writeClassFiles(
          packageDir, pkg, "class Base { private static class N {} }", "Base", "Base$N");
      makeClassFileVersionUnsupported(packageDir.resolve("Base$N.class"));
      String jaif = convertOnDemandImportOfMemberTypeN(pkg);
      assertMethod(jaif, "C", "m(Lr/N;)V");
    } finally {
      deleteRecursively(packageDir);
    }
  }

  /**
   * If the classpath counterpart of a stub member type is its own superclass, then a stub member
   * type that has no access modifier has the access modifier that the class file of its declaring
   * class lists. The classpath class {@code Base$N} extends {@code X}, which extends {@code
   * Base$N}. The class file of {@code Base} lists {@code N} as private, so a later import on demand
   * supplies {@code N}.
   */
  @Test
  public void testOnDemandImportOfStubMemberTypeWithCircularClasspathClass() throws Exception {
    String pkg = "org.checkerframework.framework.stub.circularmember";
    Path packageDir = testClassesDirectory(pkg);
    try {
      writeClassFiles(
          packageDir,
          pkg,
          "class Base { private static class N extends X {} } class X {}",
          "Base",
          "Base$N");
      writeClassFiles(
          packageDir, pkg, "class Base { static class N {} } class X extends Base.N {}", "X");
      String jaif = convertOnDemandImportOfMemberTypeN(pkg);
      assertMethod(jaif, "C", "m(Lr/N;)V");
    } finally {
      deleteRecursively(packageDir);
    }
  }

  /**
   * A superclass whose class file is too new for this JVM is unreadable, not absent, so a search
   * for an inherited member type does not skip it. The stub class {@code C} extends the classpath
   * class {@code Bad} and implements the stub interface {@code I}, which declares {@code Target}.
   * The converter cannot tell whether {@code Bad} declares a {@code Target} too, so it must not
   * resolve {@code Target} to {@code I.Target}. As a control, when the superclass is the readable
   * class {@code Good}, the converter does resolve {@code Target} to {@code I.Target}.
   */
  @Test
  public void testInheritedMemberTypeSearchStopsAtTooNewSuperclass() throws Exception {
    String pkg = "org.checkerframework.framework.stub.toonewsuperclass";
    Path packageDir = testClassesDirectory(pkg);
    try {
      writeClassFiles(packageDir, pkg, "class Good {} class Bad {}", "Good", "Bad");
      makeClassFileVersionUnsupported(packageDir.resolve("Bad.class"));
      assertMethod(convert(inheritedMemberTypeStub(pkg + ".Good")), "C", "m(Lq/I$Target;)V");
      String jaif = convert(inheritedMemberTypeStub(pkg + ".Bad"));
      assertNoMethod(jaif, "C", "m(Lq/I$Target;)V");
      // The converter emits `C.m`, with the unresolved name.
      assertMethod(jaif, "C", "m(LTarget;)V");
    } finally {
      deleteRecursively(packageDir);
    }
  }

  /**
   * A superclass that is its own superclass is unreadable, not absent, so a search for an inherited
   * member type does not skip it. The classpath class {@code Bad} extends {@code Y}, which extends
   * {@code Bad}. The stub class {@code C} extends {@code Bad} and implements the stub interface
   * {@code I}, which declares {@code Target}. The converter cannot tell whether {@code Bad}
   * declares a {@code Target} too, so it must not resolve {@code Target} to {@code I.Target}.
   */
  @Test
  public void testInheritedMemberTypeSearchStopsAtCircularSuperclass() throws Exception {
    String pkg = "org.checkerframework.framework.stub.circularsuperclass";
    Path packageDir = testClassesDirectory(pkg);
    try {
      writeClassFiles(packageDir, pkg, "class Bad extends Y {} class Y {}", "Bad");
      writeClassFiles(packageDir, pkg, "class Bad {} class Y extends Bad {}", "Y");
      String jaif = convert(inheritedMemberTypeStub(pkg + ".Bad"));
      assertNoMethod(jaif, "C", "m(Lq/I$Target;)V");
      // The converter emits `C.m`, with the unresolved name.
      assertMethod(jaif, "C", "m(LTarget;)V");
    } finally {
      deleteRecursively(packageDir);
    }
  }

  /**
   * A malformed class file whose binary name is a guess does not abort the conversion. The stub
   * class {@code C} inherits the classpath member type {@code Holder.Owner}, which declares no
   * member type {@code Bad}, so the binary name of {@code Owner.Bad}, the superclass of the stub
   * class {@code C.D}, is a guess: {@code Holder$Owner$Bad}. That is the binary name of an
   * unrelated top-level class whose class file is too new for this JVM. The converter cannot tell
   * what {@code Owner.Bad} declares, so it does not resolve {@code Target} to {@code I.Target}.
   */
  @Test
  public void testInheritedMemberTypeSearchWithTooNewGuessedSuperclass() throws Exception {
    String pkg = "org.checkerframework.framework.stub.toonewguessedsuperclass";
    Path packageDir = testClassesDirectory(pkg);
    try {
      writeClassFiles(
          packageDir,
          pkg,
          "class Holder { public static class Owner {} } class Holder$Owner$Bad {}",
          "Holder",
          "Holder$Owner",
          "Holder$Owner$Bad");
      makeClassFileVersionUnsupported(packageDir.resolve("Holder$Owner$Bad.class"));
      String jaif =
          convert(
              "package q;",
              "class C extends " + pkg + ".Holder {",
              "  class D extends Owner.Bad implements I {",
              "    void m(Target x) {}",
              "  }",
              "}",
              "interface I {",
              "  class Target {}",
              "}");
      assertNoMethod(jaif, "C$D", "m(Lq/I$Target;)V");
      // The converter emits `C$D.m`, with the unresolved name.
      assertMethod(jaif, "C$D", "m(LTarget;)V");
    } finally {
      deleteRecursively(packageDir);
    }
  }

  /**
   * A superclass that is on the classpath but cannot be loaded does not prevent the converter from
   * resolving the other names in the body of a stub class. The stub class {@code C} extends the
   * classpath class {@code Bad}, whose superclass {@code Missing} is not on the classpath. {@code
   * Bad} might inherit a member type named {@code String} or {@code List}, but treating each name
   * in the body of {@code C} as undetermined would lose the annotations on the methods of {@code
   * C}.
   */
  @Test
  public void testNamesInSubclassOfUnloadableClass() throws Exception {
    String pkg = "org.checkerframework.framework.stub.unloadablesuperclass";
    Path packageDir = testClassesDirectory(pkg);
    try {
      writeClassFiles(packageDir, pkg, "class Missing {} class Bad extends Missing {}", "Bad");
      String jaif =
          convert(
              "package q;",
              "import java.util.List;",
              "class C extends " + pkg + ".Bad {",
              "  void m(String x) {}",
              "  void n(List x) {}",
              "}");
      assertMethod(jaif, "C", "m(Ljava/lang/String;)V");
      assertMethod(jaif, "C", "n(Ljava/util/List;)V");
    } finally {
      deleteRecursively(packageDir);
    }
  }

  /**
   * The converter resolves a member type that the stub file omits, even if the superclass of the
   * declaring class cannot be loaded. The classpath class {@code Outer} declares {@code Inner} and
   * extends {@code Bad}, whose superclass {@code Missing} is not on the classpath. The stub
   * declaration of {@code Outer} omits {@code Inner}.
   */
  @Test
  public void testOmittedMemberTypeOfSubclassOfUnloadableClass() throws Exception {
    String pkg = "org.checkerframework.framework.stub.unloadableomittedmember";
    Path packageDir = testClassesDirectory(pkg);
    try {
      writeClassFiles(
          packageDir,
          pkg,
          "class Missing {} class Bad extends Missing {}"
              + " class Outer extends Bad { public static class Inner {} }",
          "Bad",
          "Outer",
          "Outer$Inner");
      String jaif =
          convert(
              "package " + pkg + ";",
              "class Outer extends Bad {}",
              "package q;",
              "import " + pkg + ".Outer;",
              "import " + pkg + ".Outer.Inner;",
              "class C {",
              "  void m(Inner x) {}",
              "  void n(Outer.Inner x) {}",
              "}");
      String inner = "L" + pkg.replace('.', '/') + "/Outer$Inner;";
      assertMethod(jaif, "C", "m(" + inner + ")V");
      assertMethod(jaif, "C", "n(" + inner + ")V");
    } finally {
      deleteRecursively(packageDir);
    }
  }

  /**
   * Returns a stub file in which a class {@code C} extends the given superclass and implements an
   * interface {@code I} that declares a member type {@code Target}, and in which a method of {@code
   * C} uses the simple name {@code Target}.
   *
   * @param superclass the fully qualified name of the superclass of {@code C}
   * @return the lines of the stub file
   */
  private static String[] inheritedMemberTypeStub(String superclass) {
    return new String[] {
      "package q;",
      "class C extends " + superclass + " implements I {",
      "  void m(Target x) {}",
      "}",
      "interface I {",
      "  class Target {}",
      "}"
    };
  }

  /**
   * A classpath class is not the counterpart of a stub member type if its class file gives it a
   * different simple name, even if it has the stub member type's binary name and is a member of the
   * counterpart of the stub member type's declaring class. The class file of {@code Base$N} names
   * it {@code O}. The stub member type {@code N}, which has no access modifier, has the access
   * modifier that the class file of {@code Base} lists for {@code N}. That is private, so a later
   * import on demand supplies {@code N}.
   */
  @Test
  public void testOnDemandImportOfStubMemberTypeWithMisnamedClasspathClass() throws Exception {
    String pkg = "org.checkerframework.framework.stub.misnamedmember";
    Path packageDir = testClassesDirectory(pkg);
    try {
      writeClassFiles(
          packageDir, pkg, "class Base { private static class N {} }", "Base", "Base$N");
      // In the class file of `Base$N`, the only CONSTANT_Utf8 entry "N" is the simple name in its
      // InnerClasses attribute.
      Path memberFile = packageDir.resolve("Base$N.class");
      byte[] bytes = Files.readAllBytes(memberFile);
      byte[] simpleNameN = {1, 0, 1, 'N'};
      int index = indexOf(bytes, simpleNameN, 0);
      Assert.assertTrue("no simple name N", index >= 0);
      Assert.assertTrue("two entries N", indexOf(bytes, simpleNameN, index + 1) < 0);
      bytes[index + 3] = 'O';
      Files.write(memberFile, bytes);
      String jaif = convertOnDemandImportOfMemberTypeN(pkg);
      assertMethod(jaif, "C", "m(Lr/N;)V");
    } finally {
      deleteRecursively(packageDir);
    }
  }

  /**
   * Changes the major version of a class file to one that is too new for any JVM that runs this
   * test, so that loading the class throws an {@link UnsupportedClassVersionError}.
   *
   * @param classFile a class file
   */
  private static void makeClassFileVersionUnsupported(Path classFile) throws IOException {
    byte[] bytes = Files.readAllBytes(classFile);
    // A class file begins with a 4-byte magic number, a 2-byte minor version, and a 2-byte major
    // version (JVMS 4.1).
    bytes[6] = (byte) 0x7F;
    bytes[7] = (byte) 0xFF;
    Files.write(classFile, bytes);
  }

  /**
   * Returns the first index, at or after {@code from}, at which {@code target} occurs in {@code
   * bytes}.
   *
   * @param bytes the array to search
   * @param target the bytes to search for
   * @param from the index at which to start the search
   * @return the first index at or after {@code from} at which {@code target} occurs, or -1
   */
  private static int indexOf(byte[] bytes, byte[] target, int from) {
    outer:
    for (int i = from; i <= bytes.length - target.length; i++) {
      for (int j = 0; j < target.length; j++) {
        if (bytes[i + j] != target[j]) {
          continue outer;
        }
      }
      return i;
    }
    return -1;
  }

  /**
   * A member type search does not skip a classpath class whose member types cannot be read. The
   * classpath class {@code D} extends {@code A} and implements {@code I}, and each of {@code A} and
   * {@code I} declares a member type {@code X}, so {@code D.X} is ambiguous. The converter can
   * neither read the member types of {@code A} nor load {@code A$X}, because the superclass of
   * {@code A.X} is not on the classpath, so it cannot tell that {@code D.X} is ambiguous. It must
   * not resolve {@code D.X} to {@code I.X}, so the name is unresolvable. The stub file writes
   * {@code D.X} in the package of {@code D}, so the converter finds {@code D} by its lookup in the
   * current package. As a control, which shows that the converter can load {@code D}, the converter
   * resolves {@code D} itself.
   */
  @Test
  public void testMemberTypeSearchStopsAtUnreadableClass() throws Exception {
    String pkg = "org.checkerframework.framework.stub.unreadable";
    Path packageDir = testClassesDirectory(pkg);
    try {
      writeClassFiles(
          packageDir,
          pkg,
          "class Missing {}"
              + " class A { public static class X extends Missing {} }"
              + " interface I { class X {} }"
              + " class D extends A implements I {}",
          "A",
          "A$X",
          "I",
          "I$X",
          "D");
      String jaif =
          convert(
              "package " + pkg + ";", //
              "class C {",
              "  void m(D.X x) {}",
              "  void n(D d) {}",
              "}");
      assertNoMethod(jaif, "C", "m(Lorg/checkerframework/framework/stub/unreadable/I$X;)V");
      assertMethod(jaif, "C", "m(LD/X;)V");
      assertMethod(jaif, "C", "n(Lorg/checkerframework/framework/stub/unreadable/D;)V");
    } finally {
      deleteRecursively(packageDir);
    }
  }

  /**
   * A search for an inherited member type does not skip a supertype whose name an import resolves
   * to an undetermined type. The stub class {@code C} extends {@code D.X}, which the stub file
   * imports on demand, and implements the stub interface {@code J}, which declares {@code Target}.
   * As in {@link #testMemberTypeSearchStopsAtUnreadableClass}, the converter cannot tell which type
   * {@code D.X} denotes, so it cannot tell whether that type declares a {@code Target} too. It must
   * not resolve {@code Target} to {@code J.Target}. (As in that test, the stub file imports {@code
   * D} on demand.) As a control, when the superclass is a type that does not exist, the converter
   * does resolve {@code Target} to {@code J.Target}.
   */
  @Test
  public void testInheritedMemberTypeSearchStopsAtUndeterminedImportedSupertype() throws Exception {
    String pkg = "org.checkerframework.framework.stub.undeterminedimportedsuper";
    Path packageDir = testClassesDirectory(pkg);
    try {
      writeClassFiles(
          packageDir,
          pkg,
          "class Missing {}"
              + " class A { public static class X extends Missing {} }"
              + " interface I { class X {} }"
              + " class D extends A implements I {}",
          "A",
          "A$X",
          "I",
          "I$X",
          "D");
      String jaif =
          convert(
              "package " + pkg + ";",
              "import " + pkg + ".*;",
              "class C extends D.X implements J {",
              "  void m(Target x) {}",
              "}",
              "interface J {",
              "  class Target {}",
              "}");
      assertNoMethod(
          jaif,
          "C",
          "m(Lorg/checkerframework/framework/stub/undeterminedimportedsuper/J$Target;)V");
      assertMethod(jaif, "C", "m(LTarget;)V");
      String absent =
          convert(
              "package " + pkg + ";",
              "import " + pkg + ".*;",
              "class C extends Nonexistent implements J {",
              "  void m(Target x) {}",
              "}",
              "interface J {",
              "  class Target {}",
              "}");
      assertMethod(
          absent,
          "C",
          "m(Lorg/checkerframework/framework/stub/undeterminedimportedsuper/J$Target;)V");
    } finally {
      deleteRecursively(packageDir);
    }
  }

  /**
   * A search for a member type that a type declaration of the stub file inherits does not skip a
   * classpath supertype whose member types cannot be read, and does not continue with outer scopes.
   * The stub class {@code C} extends the classpath class {@code A} and implements the classpath
   * interface {@code I}, which declares a member type {@code X}. The converter can neither read the
   * member types of {@code A} nor load {@code A$X}, because the superclass of {@code A.X} is not on
   * the classpath, so it cannot tell whether {@code A} declares {@code X}. It must resolve {@code
   * X}, written in the body of {@code C}, neither to {@code I.X} nor to the top-level class {@code
   * X} of the stub file.
   */
  @Test
  public void testInheritedMemberTypeSearchStopsAtUnreadableClass() throws Exception {
    String pkg = "org.checkerframework.framework.stub.unreadablesuper";
    Path packageDir = testClassesDirectory(pkg);
    try {
      writeClassFiles(
          packageDir,
          pkg,
          "class Missing {}"
              + " class A { public static class X extends Missing {} }"
              + " interface I { class X {} }",
          "A",
          "A$X",
          "I",
          "I$X");
      String jaif =
          convert(
              "package " + pkg + ";",
              "import " + pkg + ".*;",
              "class X {}",
              "class C extends A implements I {",
              "  void m(X x) {}",
              "}");
      assertNoMethod(jaif, "C", "m(Lorg/checkerframework/framework/stub/unreadablesuper/I$X;)V");
      assertNoMethod(jaif, "C", "m(Lorg/checkerframework/framework/stub/unreadablesuper/X;)V");
      assertMethod(jaif, "C", "m(LX;)V");
    } finally {
      deleteRecursively(packageDir);
    }
  }

  /**
   * As in {@link #testInheritedMemberTypeSearchStopsAtUnreadableClass}, but the stub file also
   * declares {@code A}, without its member type {@code X}. The search uses the stub declaration of
   * {@code A}, and the classpath class {@code A} declares {@code X}, which cannot be loaded. The
   * converter cannot tell whether {@code C} inherits {@code A.X}, so it must resolve {@code X}
   * neither to {@code I.X} nor to the top-level class {@code X} of the stub file.
   */
  @Test
  public void testInheritedMemberTypeSearchStopsAtUnreadableMemberOfStubClass() throws Exception {
    String pkg = "org.checkerframework.framework.stub.unreadablestubsuper";
    Path packageDir = testClassesDirectory(pkg);
    try {
      writeClassFiles(
          packageDir,
          pkg,
          "class Missing {}"
              + " class A { public static class X extends Missing {} }"
              + " interface I { class X {} }",
          "A",
          "A$X",
          "I",
          "I$X");
      String jaif =
          convert(
              "package " + pkg + ";",
              "import " + pkg + ".*;",
              "class X {}",
              "class A {}",
              "class C extends A implements I {",
              "  void m(X x) {}",
              "}");
      assertNoMethod(
          jaif, "C", "m(Lorg/checkerframework/framework/stub/unreadablestubsuper/I$X;)V");
      assertNoMethod(jaif, "C", "m(Lorg/checkerframework/framework/stub/unreadablestubsuper/X;)V");
      assertMethod(jaif, "C", "m(LX;)V");
    } finally {
      deleteRecursively(packageDir);
    }
  }

  /**
   * A member type whose class file is missing from the classpath still hides the member types of
   * the same name in the supertypes of the class that declares it (JLS 8.5). The classpath class
   * {@code Sub} extends {@code Base}, and each declares a member type {@code N}, but the class file
   * of {@code Sub.N} is missing. The converter reads from the class file of {@code Sub} that {@code
   * Sub} declares {@code N}, so it must not resolve {@code N}, written in the body of a subclass of
   * {@code Sub}, to {@code Base.N}. As controls, which show that the converter can load {@code Sub}
   * and {@code Base.N}, the converter resolves {@code Sub} and {@code Base.N}.
   */
  @Test
  public void testMissingMemberTypeClassFileHidesInheritedMemberType() throws Exception {
    String pkg = "org.checkerframework.framework.stub.missingmemberfile";
    Path packageDir = testClassesDirectory(pkg);
    try {
      writeClassFiles(
          packageDir,
          pkg,
          "class Base { public static class N {} }"
              + " class Sub extends Base { public static class N {} }",
          "Base",
          "Base$N",
          "Sub");
      String jaif =
          convert(
              "package " + pkg + ";",
              "import " + pkg + ".*;",
              "class C extends Sub {",
              "  void m(N x) {}",
              "  void n(Base.N y) {}",
              "  void o(Sub z) {}",
              "}");
      assertNoMethod(
          jaif, "C", "m(Lorg/checkerframework/framework/stub/missingmemberfile/Base$N;)V");
      assertMethod(jaif, "C", "m(LN;)V");
      assertMethod(jaif, "C", "n(Lorg/checkerframework/framework/stub/missingmemberfile/Base$N;)V");
      assertMethod(jaif, "C", "o(Lorg/checkerframework/framework/stub/missingmemberfile/Sub;)V");
    } finally {
      deleteRecursively(packageDir);
    }
  }

  /**
   * A malformed class file whose binary name is that of a member type of a classpath class, but
   * that the class does not declare, does not hide a member type that the class inherits, nor does
   * it stop the conversion. The classpath class {@code Sub} inherits {@code Base.N}, and the file
   * {@code Sub$N.class} is not a class file.
   */
  @Test
  public void testMalformedUnrelatedClassDoesNotHideInheritedMemberType() throws Exception {
    String pkg = "org.checkerframework.framework.stub.malformedunrelated";
    Path packageDir = testClassesDirectory(pkg);
    try {
      writeClassFiles(
          packageDir,
          pkg,
          "class Base { public static class N {} } class Sub extends Base {}",
          "Base",
          "Base$N",
          "Sub");
      Files.write(
          packageDir.resolve("Sub$N.class"), "not a class file".getBytes(StandardCharsets.UTF_8));
      String jaif =
          convert(
              "package " + pkg + ";", //
              "class C extends Sub {",
              "  void m(N x) {}",
              "}");
      assertMethod(
          jaif, "C", "m(Lorg/checkerframework/framework/stub/malformedunrelated/Base$N;)V");
    } finally {
      deleteRecursively(packageDir);
    }
  }

  /**
   * The converter reads the class file of a class whose name contains a non-ASCII character, which
   * is percent-encoded in the URL of the class file. The classpath class {@code Caf\u00e9} inherits
   * the member type {@code X} from {@code Base}, and it declares a member type {@code N} that
   * cannot be loaded, because its superclass is not on the classpath. So, only the class file of
   * {@code Caf\u00e9} shows that {@code Caf\u00e9} does not declare {@code X}.
   */
  @Test
  public void testMemberTypeOfClassWithNonAsciiName() throws Exception {
    String pkg = "org.checkerframework.framework.stub.nonasciiname";
    Path packageDir = testClassesDirectory(pkg);
    try {
      packageDir.resolve("Caf\u00e9.class");
    } catch (InvalidPathException e) {
      Assume.assumeNoException("file names cannot contain non-ASCII characters", e);
    }
    try {
      writeClassFiles(
          packageDir,
          pkg,
          // The Unicode escape makes the source file independent of the compiler's default
          // encoding.
          "class Missing {}"
              + " class Base { public static class X {} }"
              + " class Caf\\u00e9 extends Base { public static class N extends Missing {} }",
          "Base",
          "Base$X",
          "Caf\u00e9",
          "Caf\u00e9$N");
      String jaif =
          convert(
              "package " + pkg + ";",
              "import " + pkg + ".*;",
              "class C {",
              "  void m(Caf\u00e9.X x) {}",
              "}");
      assertMethod(jaif, "C", "m(L" + pkg.replace('.', '/') + "/Base$X;)V");
    } finally {
      deleteRecursively(packageDir);
    }
  }

  /**
   * A member type search finds a member type of a classpath class that declares another member type
   * that cannot be loaded. The classpath class {@code D} extends {@code A} and implements {@code
   * I}, and each of {@code A} and {@code I} declares a member type {@code X}, so {@code D.X} is
   * ambiguous. The member type {@code N} of {@code A} cannot be loaded, because its superclass is
   * not on the classpath, so the converter cannot read all the member types of {@code A}. The
   * converter nonetheless finds {@code A.X}, the first member type {@code X} that it finds when the
   * classpath is complete, and it does not skip {@code A} and resolve {@code D.X} to {@code I.X}.
   * The stub file writes {@code D.X} in the package of {@code D}, so the converter finds {@code D}
   * by its lookup in the current package.
   */
  @Test
  public void testMemberTypeOfClassWithUnloadableSiblingMemberType() throws Exception {
    String pkg = "org.checkerframework.framework.stub.unreadablesibling";
    Path packageDir = testClassesDirectory(pkg);
    try {
      writeClassFiles(
          packageDir,
          pkg,
          "class Missing {}"
              + " class A { public static class X {} public static class N extends Missing {} }"
              + " interface I { class X {} }"
              + " class D extends A implements I {}",
          "A",
          "A$X",
          "A$N",
          "I",
          "I$X",
          "D");
      String jaif =
          convert(
              "package " + pkg + ";", //
              "class C {",
              "  void m(D.X x) {}",
              "}");
      assertNoMethod(jaif, "C", "m(Lorg/checkerframework/framework/stub/unreadablesibling/I$X;)V");
      assertMethod(jaif, "C", "m(Lorg/checkerframework/framework/stub/unreadablesibling/A$X;)V");
    } finally {
      deleteRecursively(packageDir);
    }
  }

  /**
   * A search for a member type that a type declaration of the stub file inherits finds a member
   * type of a classpath supertype that declares another member type that cannot be loaded. The stub
   * class {@code C} extends the classpath class {@code A} and implements the classpath interface
   * {@code I}, and each of {@code A} and {@code I} declares a member type {@code X}. The member
   * type {@code N} of {@code A} cannot be loaded, because its superclass is not on the classpath,
   * so the converter cannot read all the member types of {@code A}. The converter nonetheless
   * resolves {@code X}, written in the body of {@code C}, to {@code A.X}, and neither to {@code
   * I.X} nor to the top-level class {@code X} of the stub file.
   */
  @Test
  public void testInheritedMemberTypeOfClassWithUnloadableSiblingMemberType() throws Exception {
    String pkg = "org.checkerframework.framework.stub.unreadablesiblingsuper";
    Path packageDir = testClassesDirectory(pkg);
    try {
      writeClassFiles(
          packageDir,
          pkg,
          "class Missing {}"
              + " class A { public static class X {} public static class N extends Missing {} }"
              + " interface I { class X {} }",
          "A",
          "A$X",
          "A$N",
          "I",
          "I$X");
      String jaif =
          convert(
              "package " + pkg + ";",
              "import " + pkg + ".*;",
              "class X {}",
              "class C extends A implements I {",
              "  void m(X x) {}",
              "}");
      assertNoMethod(
          jaif, "C", "m(Lorg/checkerframework/framework/stub/unreadablesiblingsuper/I$X;)V");
      assertNoMethod(
          jaif, "C", "m(Lorg/checkerframework/framework/stub/unreadablesiblingsuper/X;)V");
      assertMethod(
          jaif, "C", "m(Lorg/checkerframework/framework/stub/unreadablesiblingsuper/A$X;)V");
    } finally {
      deleteRecursively(packageDir);
    }
  }

  /**
   * A member type search does not skip a classpath class whose class file disagrees with the class
   * file of one of its member types. The classpath class {@code D} extends {@code Q$A} and
   * implements {@code I}, and each of {@code Q$A} and {@code I} declares a member type {@code X},
   * so {@code D.X} is ambiguous. The class file of {@code Q$A} lists {@code Q$A$X} as its member
   * type {@code X}, but the class file of {@code Q$A$X} is that of a member type {@code A$X} of
   * {@code Q}, and the class file of {@code Q} lists no member types. Therefore, reading the simple
   * name of {@code Q$A$X} throws an {@link IncompatibleClassChangeError}. The converter cannot tell
   * whether {@code Q$A} declares a member type {@code X}, so it must not resolve {@code D.X} to
   * {@code I.X}, and the name is unresolvable. As controls, which show that the converter can load
   * the classes of this test, the converter resolves {@code D}, and it resolves {@code E.X}, where
   * {@code E} implements only {@code I}, to {@code I.X}.
   */
  @Test
  public void testMemberTypeSearchStopsAtIncompatibleClass() throws Exception {
    String pkg = "org.checkerframework.framework.stub.incompatible";
    Path packageDir = testClassesDirectory(pkg);
    try {
      writeClassFiles(
          packageDir,
          pkg,
          "class Q$A { public static class X {} }"
              + " interface I { class X {} }"
              + " class D extends Q$A implements I {}"
              + " class E implements I {}",
          "Q$A",
          "I",
          "I$X",
          "D",
          "E");
      // A member type whose binary name is that of `Q$A.X`, but which `Q` declares.
      writeClassFiles(packageDir, pkg, "class Q { public static class A$X {} }", "Q$A$X");
      // A class `Q` that declares no member types.
      writeClassFiles(packageDir, pkg, "class Q {}", "Q");
      String jaif =
          convert(
              "package " + pkg + ";",
              "import " + pkg + ".*;",
              "class C {",
              "  void m(D.X x) {}",
              "  void n(E.X x) {}",
              "  void o(D x) {}",
              "}");
      assertNoMethod(jaif, "C", "m(Lorg/checkerframework/framework/stub/incompatible/I$X;)V");
      assertMethod(jaif, "C", "m(LD/X;)V");
      assertMethod(jaif, "C", "n(Lorg/checkerframework/framework/stub/incompatible/I$X;)V");
      assertMethod(jaif, "C", "o(Lorg/checkerframework/framework/stub/incompatible/D;)V");
    } finally {
      deleteRecursively(packageDir);
    }
  }

  /**
   * A member type search does not stop at a classpath class whose class file lists no member type
   * of the sought name, even if a class with the member type's binary name is loadable but
   * disagrees with the class file of the class that it names as its declaring class. The classpath
   * class {@code D} extends {@code Q$A} and implements {@code I}, which declares a member type
   * {@code X}. The class file of {@code Q$A} lists no member types. The class file of {@code Q$A$X}
   * is that of a member type {@code A$X} of {@code Q}, and the class file of {@code Q} lists no
   * member types, so reading the declaring class of {@code Q$A$X} throws an {@link
   * IncompatibleClassChangeError}. {@code Q$A} does not declare {@code X}, so the converter
   * resolves {@code D.X} to {@code I.X}.
   */
  @Test
  public void testMemberTypeSearchSkipsIncompatibleUnrelatedClass() throws Exception {
    String pkg = "org.checkerframework.framework.stub.incompatibleunrelated";
    Path packageDir = testClassesDirectory(pkg);
    try {
      writeClassFiles(
          packageDir,
          pkg,
          "class Q$A {} interface I { class X {} } class D extends Q$A implements I {}",
          "Q$A",
          "I",
          "I$X",
          "D");
      // A member type whose binary name is that of a member type `X` of `Q$A`, but which `Q`
      // declares.
      writeClassFiles(packageDir, pkg, "class Q { public static class A$X {} }", "Q$A$X");
      // A class `Q` that declares no member types.
      writeClassFiles(packageDir, pkg, "class Q {}", "Q");
      String jaif =
          convert(
              "package " + pkg + ";",
              "import " + pkg + ".*;",
              "class C {",
              "  void m(D.X x) {}",
              "}");
      assertMethod(
          jaif, "C", "m(Lorg/checkerframework/framework/stub/incompatibleunrelated/I$X;)V");
    } finally {
      deleteRecursively(packageDir);
    }
  }

  /**
   * A member type that a classpath class declares, according to its class file, but that cannot be
   * loaded is still the member type that a name denotes via an import on demand. The stub file
   * declares {@code Owner} without its member type {@code N}, and the class file of {@code Owner$N}
   * is missing. So a later import on demand, whose {@code Owner} declares {@code N}, does not
   * supply {@code Owner.N}.
   */
  @Test
  public void testOnDemandImportOfUnloadableMemberTypeOfStubType() throws Exception {
    String pkg = "org.checkerframework.framework.stub.unloadableondemand";
    Path packageDir = testClassesDirectory(pkg);
    try {
      writeClassFiles(packageDir, pkg, "class Owner { public static class N {} }", "Owner");
      String jaif =
          convert(
              "package q;",
              "import " + pkg + ".*;",
              "import r.*;",
              "class C {",
              "  void m(Owner.N x) {}",
              "}",
              "package " + pkg + ";",
              "public class Owner {}",
              "package r;",
              "public class Owner {",
              "  public static class N {}",
              "}");
      assertNoMethod(jaif, "C", "m(Lr/Owner$N;)V");
      assertMethod(
          jaif, "C", "m(Lorg/checkerframework/framework/stub/unloadableondemand/Owner$N;)V");
    } finally {
      deleteRecursively(packageDir);
    }
  }

  /**
   * As for {@link #testOnDemandImportOfUnloadableMemberTypeOfStubType}, but the stub file does not
   * declare {@code Owner}, so only the class file of {@code Owner} shows that it declares {@code
   * N}. The converter uses the binary name of {@code Owner.N}, which it knows though it cannot load
   * {@code Owner$N}. It cannot tell which member types {@code Owner.N} has, so it leaves {@code
   * Owner.N.X} unresolved, rather than guessing its binary name or letting the later import on
   * demand supply it.
   */
  @Test
  public void testOnDemandImportOfUnloadableMemberTypeOfClasspathType() throws Exception {
    String pkg = "org.checkerframework.framework.stub.unloadableclasspathondemand";
    Path packageDir = testClassesDirectory(pkg);
    try {
      writeClassFiles(packageDir, pkg, "public class Owner { public static class N {} }", "Owner");
      String jaif =
          convert(
              "package q;",
              "import " + pkg + ".*;",
              "import r.*;",
              "class C {",
              "  void m(Owner.N x) {}",
              "  void m2(Owner.N.X x) {}",
              "}",
              "package r;",
              "public class Owner {",
              "  public static class N {",
              "    public static class X {}",
              "  }",
              "}");
      String pkgPath = pkg.replace('.', '/');
      assertNoMethod(jaif, "C", "m(Lr/Owner$N;)V");
      assertMethod(jaif, "C", "m(L" + pkgPath + "/Owner$N;)V");
      assertNoMethod(jaif, "C", "m2(Lr/Owner$N$X;)V");
      assertNoMethod(jaif, "C", "m2(L" + pkgPath + "/Owner$N$X;)V");
      assertMethod(jaif, "C", "m2(LOwner/N/X;)V");
    } finally {
      deleteRecursively(packageDir);
    }
  }

  /**
   * A loadable class with the binary name of a stub member type is not proved to be unrelated to
   * the stub member type merely because the class that it names as its declaring class cannot be
   * loaded. The classpath class {@code Outer.Inner} declares a member type {@code N}, but the class
   * file of {@code Outer} is missing. The stub class {@code Outer.Inner} omits {@code N} and
   * implements {@code I}, which declares its own {@code N}. The converter cannot tell whether
   * {@code Outer$Inner} is the counterpart of {@code Outer.Inner}, so it must not resolve {@code
   * N}, written in the body of {@code Inner}, to {@code I.N}.
   */
  @Test
  public void testUnverifiedDeclaringClassDoesNotProveCounterpartAbsent() throws Exception {
    String pkg = "org.checkerframework.framework.stub.unverifieddeclaring";
    Path packageDir = testClassesDirectory(pkg);
    try {
      writeClassFiles(
          packageDir,
          pkg,
          "class Outer { public static class Inner { public static class N {} } }",
          "Outer$Inner",
          "Outer$Inner$N");
      String jaif =
          convert(
              "package " + pkg + ";",
              "class Outer {",
              "  static class Inner implements I {",
              "    void m(N x) {}",
              "  }",
              "}",
              "interface I {",
              "  class N {}",
              "}");
      String pkgPath = pkg.replace('.', '/');
      assertNoMethod(jaif, "Outer$Inner", "m(L" + pkgPath + "/I$N;)V");
      assertMethod(jaif, "Outer$Inner", "m(LN;)V");
    } finally {
      deleteRecursively(packageDir);
    }
  }

  /**
   * A member type that a classpath class declares, but that cannot be loaded, does not stop a
   * search for an inherited member type if the class file of the classpath class shows that the
   * member type is private. The stub file declares {@code A} without its private member type {@code
   * N}, whose class file is missing. So {@code C}, which extends {@code A} and implements {@code
   * I}, inherits {@code I.N}.
   */
  @Test
  public void testPrivateUnloadableMemberTypeIsNotInherited() throws Exception {
    String pkg = "org.checkerframework.framework.stub.privateunloadable";
    Path packageDir = testClassesDirectory(pkg);
    try {
      writeClassFiles(
          packageDir,
          pkg,
          "class A { private static class N {} } interface I { class N {} }",
          "A",
          "I",
          "I$N");
      String jaif =
          convert(
              "package q;",
              "abstract class C extends " + pkg + ".A implements " + pkg + ".I {",
              "  void m(N x) {}",
              "}",
              "package " + pkg + ";",
              "public class A {}");
      assertMethod(jaif, "C", "m(Lorg/checkerframework/framework/stub/privateunloadable/I$N;)V");
    } finally {
      deleteRecursively(packageDir);
    }
  }

  /**
   * A loadable class whose binary name is that of a member type of a classpath class, but that is
   * not a member type of it, does not hide a member type that the class inherits, if the class's
   * class file lists no member type of that name, even though another member type of the class
   * cannot be loaded. The stub class {@code C} extends the classpath class {@code B}, whose member
   * type {@code X} implements {@code I}, which declares a member type {@code Y}. The member type
   * {@code N} of {@code X} cannot be loaded, because its superclass is not on the classpath. The
   * top-level class {@code B$X$Y} has the binary name of a member type {@code Y} of {@code X}, but
   * the class file of {@code X} lists only {@code N}, so the converter resolves {@code X.Y} to
   * {@code I.Y}.
   */
  @Test
  public void testUnrelatedClassWithMemberBinaryNameDoesNotHideInheritedMemberType()
      throws Exception {
    String pkg = "org.checkerframework.framework.stub.dollarnameinherited";
    Path packageDir = testClassesDirectory(pkg);
    try {
      writeClassFiles(
          packageDir,
          pkg,
          "class Missing {}"
              + " interface I { class Y {} }"
              + " class B { public static class X implements I {"
              + " public static class N extends Missing {} } }"
              + " class B$X$Y {}",
          "B",
          "B$X",
          "B$X$N",
          "I",
          "I$Y",
          "B$X$Y");
      String jaif =
          convert(
              "package " + pkg + ";", //
              "class C extends B {",
              "  void m(X.Y y) {}",
              "}");
      String pkgPath = pkg.replace('.', '/');
      assertNoMethod(jaif, "C", "m(L" + pkgPath + "/B$X$Y;)V");
      assertMethod(jaif, "C", "m(L" + pkgPath + "/I$Y;)V");
    } finally {
      deleteRecursively(packageDir);
    }
  }

  /**
   * The converter does not treat a member type as absent merely because neither its class file nor
   * that of the class that declares it is available. The classpath class {@code A} declares a
   * member type {@code N}, and the package also has a top-level class {@code N}. After {@code A} is
   * loaded, the class files of {@code A} and {@code A$N} are deleted. The converter cannot tell
   * whether {@code A} declares {@code N}, so it must not resolve {@code N}, written in the body of
   * the stub class {@code C}, which extends {@code A}, to the top-level class {@code N}.
   */
  @Test
  public void testUnreadableOwnerDoesNotProveMemberTypeAbsent() throws Exception {
    String pkg = "org.checkerframework.framework.stub.unreadableowner";
    Path packageDir = testClassesDirectory(pkg);
    try {
      writeClassFiles(
          packageDir, pkg, "class N {} class A { public static class N {} }", "A", "A$N", "N");
      // Load `A`, then delete the class files of `A` and of its member type.
      Class.forName(pkg + ".A", false, ToIndexFileConverter.class.getClassLoader());
      Files.delete(packageDir.resolve("A.class"));
      Files.delete(packageDir.resolve("A$N.class"));
      String jaif =
          convert(
              "package " + pkg + ";",
              "import " + pkg + ".*;",
              "class C extends A {",
              "  void m(N x) {}",
              "}");
      String pkgPath = pkg.replace('.', '/');
      assertNoMethod(jaif, "C", "m(L" + pkgPath + "/N;)V");
      assertNoMethod(jaif, "C", "m(L" + pkgPath + "/A$N;)V");
      // The converter emits `C.m`, with the unresolved name.
      assertMethod(jaif, "C", "m(LN;)V");
    } finally {
      deleteRecursively(packageDir);
    }
  }

  /**
   * A classpath counterpart of a stub declaration that exists but cannot be loaded might declare a
   * member type that the stub declaration omits. The classpath classes {@code Sub} and {@code Base}
   * each declare a member type {@code N}, and the class file of {@code Sub} has a version that is
   * too new for any JVM. The stub file declares {@code Sub extends Base} and omits {@code Sub.N}.
   * The converter cannot tell whether {@code Sub} declares {@code N}, so it must not resolve {@code
   * Sub.N} to {@code Base.N}.
   */
  @Test
  public void testUnloadableCounterpartDoesNotProveMemberTypeAbsent() throws Exception {
    String pkg = "org.checkerframework.framework.stub.unloadablecounterpart";
    Path packageDir = testClassesDirectory(pkg);
    try {
      writeClassFiles(
          packageDir,
          pkg,
          "class Base { public static class N {} }"
              + " class Sub extends Base { public static class N {} }",
          "Base",
          "Base$N",
          "Sub",
          "Sub$N");
      // Set the major version of the class file of `Sub` to 0xFFFF.
      Path subClassFile = packageDir.resolve("Sub.class");
      byte[] bytes = Files.readAllBytes(subClassFile);
      bytes[6] = (byte) 0xFF;
      bytes[7] = (byte) 0xFF;
      Files.write(subClassFile, bytes);
      String jaif =
          convert(
              "package " + pkg + ";",
              "class Sub extends Base {}",
              "class C {",
              "  void m(Sub.N x) {}",
              "}");
      String pkgPath = pkg.replace('.', '/');
      assertNoMethod(jaif, "C", "m(L" + pkgPath + "/Base$N;)V");
      assertMethod(jaif, "C", "m(LSub/N;)V");
    } finally {
      deleteRecursively(packageDir);
    }
  }

  /**
   * A class file whose InnerClasses attribute is malformed does not prove that the class declares
   * no member type of a given name. The classpath class {@code A} declares {@code N}, whose class
   * file is missing. After {@code A} is loaded, its class file is changed so that the outer class
   * of {@code N} is an entry of the constant pool that is not a class. The converter cannot
   * determine whether {@code A} declares {@code N}, so it must not resolve {@code N}, written in a
   * subclass of {@code A} that implements {@code I}, to {@code I.N}.
   */
  @Test
  public void testMalformedOuterClassIndexDoesNotProveMemberTypeAbsent() throws Exception {
    String pkg = "org.checkerframework.framework.stub.malformedouterindex";
    Path packageDir = testClassesDirectory(pkg);
    try {
      writeClassFiles(
          packageDir,
          pkg,
          "class A { static class N {} } interface I { class N {} }"
              + " class B extends A implements I {}",
          "A",
          "I",
          "I$N",
          "B");
      Class.forName(pkg + ".A", false, ToIndexFileConverter.class.getClassLoader());
      Path classFile = packageDir.resolve("A.class");
      byte[] bytes = Files.readAllBytes(classFile);
      // The length and the number of entries of an InnerClasses attribute that has one entry (JVMS
      // 4.7.6).  The entry's items, each of 2 bytes, follow:  inner_class_info_index,
      // outer_class_info_index, inner_name_index, and inner_class_access_flags.
      byte[] attributeStart = {0, 0, 0, 10, 0, 1};
      int index = indexOf(bytes, attributeStart, 0);
      Assert.assertTrue("no InnerClasses attribute", index >= 0);
      Assert.assertTrue(
          "two possible InnerClasses attributes", indexOf(bytes, attributeStart, index + 1) < 0);
      int outerClassInfo = index + attributeStart.length + 2;
      // Replace the outer class by the simple name, which is a CONSTANT_Utf8 entry.
      System.arraycopy(bytes, outerClassInfo + 2, bytes, outerClassInfo, 2);
      Files.write(classFile, bytes);
      String jaif =
          convert(
              "package q;", //
              "class C extends " + pkg + ".B {",
              "  void m(N x) {}",
              "}");
      assertNoMethod(jaif, "C", "m(L" + pkg.replace('.', '/') + "/I$N;)V");
      assertMethod(jaif, "C", "m(LN;)V");
    } finally {
      deleteRecursively(packageDir);
    }
  }

  /**
   * A class file whose InnerClasses attribute gives a member type a simple name that disagrees with
   * the member type's binary name does not prove that the class declares no member type of either
   * name. The classpath class {@code A} declares {@code N}, whose class file is missing, and the
   * class file of {@code A} names {@code A$N} {@code O}. The converter cannot determine whether
   * {@code A} declares {@code N}, so it must not resolve {@code N}, written in a subclass of {@code
   * A}, to the member type {@code N} of the superclass {@code Base} of {@code A}. The inconsistent
   * entry does not affect the lookup of another member type of {@code Base}, {@code P}.
   */
  @Test
  public void testMisnamedInnerClassesEntryDoesNotProveMemberTypeAbsent() throws Exception {
    String pkg = "org.checkerframework.framework.stub.misnamedinnerclassesentry";
    Path packageDir = testClassesDirectory(pkg);
    try {
      writeClassFiles(
          packageDir,
          pkg,
          "class A extends Base { public static class N {} }"
              + " class Base { public static class N {} public static class P {} }",
          "A",
          "Base",
          "Base$N",
          "Base$P");
      // In the class file of `A`, the only CONSTANT_Utf8 entry "N" is the simple name in its
      // InnerClasses attribute.
      Path classFile = packageDir.resolve("A.class");
      byte[] bytes = Files.readAllBytes(classFile);
      byte[] simpleNameN = {1, 0, 1, 'N'};
      int index = indexOf(bytes, simpleNameN, 0);
      Assert.assertTrue("no simple name N", index >= 0);
      Assert.assertTrue("two entries N", indexOf(bytes, simpleNameN, index + 1) < 0);
      bytes[index + 3] = 'O';
      Files.write(classFile, bytes);
      String jaif =
          convert(
              "package q;", //
              "class C extends " + pkg + ".A {",
              "  void m(N x) {}",
              "  void n(P x) {}",
              "}");
      String pkgPath = pkg.replace('.', '/');
      assertNoMethod(jaif, "C", "m(L" + pkgPath + "/Base$N;)V");
      assertMethod(jaif, "C", "m(LN;)V");
      assertMethod(jaif, "C", "n(L" + pkgPath + "/Base$P;)V");
    } finally {
      deleteRecursively(packageDir);
    }
  }

  /**
   * An annotation interface whose class file is too new for this JVM has an unknown
   * {@code @Target}, so the converter records an annotation of that interface as a declaration
   * annotation, rather than failing. The classpath class {@code C} declares the annotation
   * interface {@code N}, whose {@code @Target} is {@code TYPE_USE}, and the stub declaration of
   * {@code C} omits {@code N}.
   */
  @Test
  public void testUnreadableAnnotationInterfaceIsDeclarationAnnotation() throws Exception {
    String pkg = "org.checkerframework.framework.stub.unreadableannotation";
    Path packageDir = testClassesDirectory(pkg);
    try {
      writeClassFiles(
          packageDir,
          pkg,
          "class C { @java.lang.annotation.Target(java.lang.annotation.ElementType.TYPE_USE)"
              + " @interface N {} }",
          "C",
          "C$N");
      makeClassFileVersionUnsupported(packageDir.resolve("C$N.class"));
      AScene scene =
          sceneOfStub(
              "package " + pkg + ";", //
              "class C {",
              "  void m(@N String s) {}",
              "}");
      AField param =
          scene.classes.get(pkg + ".C").methods.get("m(Ljava/lang/String;)V").parameters.get(0);
      Assert.assertNotNull("@N was not recorded on the parameter", param.lookup("N"));
      Assert.assertNull("@N was recorded on the type", param.type.lookup("N"));
    } finally {
      deleteRecursively(packageDir);
    }
  }

  /**
   * A single-type import of a class whose class file is too new for this JVM still shadows a type
   * that a later import on demand makes available. The converter cannot read the imported class, so
   * it leaves the name unresolved rather than failing or resolving it to the other type.
   */
  @Test
  public void testSingleTypeImportOfTooNewClassShadowsOnDemandImport() throws Exception {
    String pkg = "org.checkerframework.framework.stub.toonewimport";
    Path packageDir = testClassesDirectory(pkg);
    try {
      writeClassFiles(packageDir, pkg, "class N {}", "N");
      makeClassFileVersionUnsupported(packageDir.resolve("N.class"));
      String jaif =
          convert(
              "package q;",
              "import " + pkg + ".N;",
              "import r.*;",
              "class C {",
              "  void m(N x) {}",
              "}",
              "package r;",
              "public class N {}");
      assertNoMethod(jaif, "C", "m(Lr/N;)V");
      assertMethod(jaif, "C", "m(LN;)V");
    } finally {
      deleteRecursively(packageDir);
    }
  }

  /**
   * A member type that a classpath class declares but that cannot be loaded, because its superclass
   * is not on the classpath, still shadows a type that a later import on demand makes available.
   * The stub file does not declare the class {@code Owner}, so the converter consults its class
   * file. As a control, when {@code Owner} declares no member type {@code N}, the later import on
   * demand supplies {@code N}.
   */
  @Test
  public void testOnDemandImportOfUnloadableClasspathMemberTypeShadowsLaterImport()
      throws Exception {
    String pkg = "org.checkerframework.framework.stub.unloadableondemand";
    Path packageDir = testClassesDirectory(pkg);
    try {
      writeClassFiles(
          packageDir,
          pkg,
          "class Missing {} class Owner { public static class N extends Missing {} }"
              + " class Other {}",
          "Owner",
          "Owner$N",
          "Other");
      String[] stub = {
        "package q;",
        "import " + pkg + ".OWNER.*;",
        "import r.*;",
        "class C {",
        "  void m(N x) {}",
        "}",
        "package r;",
        "public class N {}"
      };
      String[] controlStub = stub.clone();
      controlStub[1] = controlStub[1].replace("OWNER", "Other");
      assertMethod(convert(controlStub), "C", "m(Lr/N;)V");
      stub[1] = stub[1].replace("OWNER", "Owner");
      String jaif = convert(stub);
      assertNoMethod(jaif, "C", "m(Lr/N;)V");
      assertMethod(jaif, "C", "m(LN;)V");
    } finally {
      deleteRecursively(packageDir);
    }
  }

  /**
   * The converter does not read the {@code @Target} of an annotation interface from a class whose
   * binary name could only be guessed from a member type that cannot be loaded. The classpath class
   * {@code C} declares a member type {@code N}, which cannot be loaded because its superclass is
   * not on the classpath, so the member types that {@code N} inherits are unknown, and its class
   * file does not list a member type {@code X}. The unrelated top-level annotation interface {@code
   * C$N$X}, whose {@code @Target} is {@code TYPE_USE}, has the binary name of a member type {@code
   * X} of {@code N}. The converter leaves {@code N.X} unresolved and records {@code @N.X} and
   * {@code @C.N.X} as declaration annotations. Those references do not affect a later reference to
   * the top-level annotation interface, by its fully qualified name or as {@code @C$N$X}, which the
   * converter records as a type annotation.
   */
  @Test
  public void testGuessedMemberOfUnloadableMemberTypeHasUnknownTargets() throws Exception {
    String pkg = "org.checkerframework.framework.stub.unloadableannotationowner";
    Path packageDir = testClassesDirectory(pkg);
    try {
      writeClassFiles(
          packageDir,
          pkg,
          "class Missing {} class C { static class N extends Missing {} }"
              + " @java.lang.annotation.Target(java.lang.annotation.ElementType.TYPE_USE)"
              + " @interface C$N$X {}",
          "C",
          "C$N",
          "C$N$X");
      AScene scene =
          sceneOfStub(
              "package " + pkg + ";",
              "class C {",
              "  void m(@N.X String s) {}",
              "  void n(@C.N.X String s) {}",
              "  void o(@" + pkg + ".C$N$X String s) {}",
              "  void p(@C$N$X String s) {}",
              "}");
      AClass clazz = scene.classes.get(pkg + ".C");
      AField oParam = clazz.methods.get("o(Ljava/lang/String;)V").parameters.get(0);
      String exactName = pkg + ".C$N$X";
      Assert.assertNull("@C$N$X was recorded on the parameter", oParam.lookup(exactName));
      Assert.assertNotNull("@C$N$X was not recorded on the type", oParam.type.lookup(exactName));
      AField mParam = clazz.methods.get("m(Ljava/lang/String;)V").parameters.get(0);
      Assert.assertNotNull("@N.X was not recorded on the parameter", mParam.lookup("N.X"));
      Assert.assertNull("@N.X was recorded on the type", mParam.type.lookup("N.X"));
      AField nParam = clazz.methods.get("n(Ljava/lang/String;)V").parameters.get(0);
      Assert.assertNotNull("@C.N.X was not recorded on the parameter", nParam.lookup("C.N.X"));
      Assert.assertNull("@C.N.X was recorded on the type", nParam.type.lookup("C.N.X"));
      AField pParam = clazz.methods.get("p(Ljava/lang/String;)V").parameters.get(0);
      Assert.assertNotNull("@C$N$X was not recorded on the type", pParam.type.lookup("C$N$X"));
      Assert.assertNull("@C$N$X was recorded on the parameter", pParam.lookup("C$N$X"));
    } finally {
      deleteRecursively(packageDir);
    }
  }

  /**
   * A name whose binary name is a guess, because the stub class {@code A} has no member type {@code
   * Missing}, does not denote a member type of an unrelated top-level class {@code A$Missing}, even
   * though the simple name of that member type is the last identifier of the name. The converter
   * records {@code @A.Missing.N} as a declaration annotation, and {@code D}, which extends {@code
   * A.Missing.Base}, does not inherit {@code Marker}.
   */
  @Test
  public void testGuessedMemberOfUnrelatedTopLevelClass() throws Exception {
    String pkg = "org.checkerframework.framework.stub.guessedownerchain";
    Path packageDir = testClassesDirectory(pkg);
    try {
      writeClassFiles(
          packageDir,
          pkg,
          "class A$Missing {"
              + " @java.lang.annotation.Target(java.lang.annotation.ElementType.TYPE_USE)"
              + " @interface N {}"
              + " static class Base { static class Marker {} } }",
          "A$Missing",
          "A$Missing$N",
          "A$Missing$Base",
          "A$Missing$Base$Marker");
      AScene scene = new AScene();
      String jaif =
          convert(
              scene,
              "package " + pkg + ";",
              "class A {}",
              "class C {",
              "  void m(@A.Missing.N String s) {}",
              "}",
              "class D extends A.Missing.Base {",
              "  void m(Marker x) {}",
              "}");
      AField param =
          scene.classes.get(pkg + ".C").methods.get("m(Ljava/lang/String;)V").parameters.get(0);
      Assert.assertNotNull(
          "@A.Missing.N was not recorded on the parameter", param.lookup("A.Missing.N"));
      Assert.assertNull("@A.Missing.N was recorded on the type", param.type.lookup("A.Missing.N"));
      assertNoMethod(jaif, "D", "m(L" + pkg.replace('.', '/') + "/A$Missing$Base$Marker;)V");
      // The converter emits `D.m`, whatever its descriptor.
      Assert.assertEquals(jaif, 1, scene.classes.get(pkg + ".D").methods.size());
    } finally {
      deleteRecursively(packageDir);
    }
  }

  /**
   * An import on demand that makes available a qualified name whose last identifier names a member
   * type that cannot be loaded determines the type that the name denotes, so a later import on
   * demand does not supply it. The stub class {@code A} extends the stub class {@code Base}, which
   * declares a member type {@code B}. The classpath class {@code Base.B} declares a member type
   * {@code N}, which cannot be loaded because its superclass is not on the classpath. A later
   * import makes available the stub type {@code r.A.B.N}.
   */
  @Test
  public void testUnloadableMemberTypeViaOnDemandImportShadowsLaterImport() throws Exception {
    String pkg = "org.checkerframework.framework.stub.unloadableimported";
    Path packageDir = testClassesDirectory(pkg);
    try {
      writeClassFiles(
          packageDir,
          pkg,
          "class Missing {}"
              + " class Base { public static class B {"
              + " public static class N extends Missing {} } }",
          "Base",
          "Base$B",
          "Base$B$N");
      String jaif =
          convert(
              "package q;",
              "import " + pkg + ".*;",
              "import r.*;",
              "class C {",
              "  void m(A.B.N x) {}",
              "}",
              "package " + pkg + ";",
              "class Base {",
              "  public static class B {}",
              "}",
              "public class A extends Base {}",
              "package r;",
              "public class A {",
              "  public static class B {",
              "    public static class N {}",
              "  }",
              "}");
      String pkgPath = pkg.replace('.', '/');
      assertNoMethod(jaif, "C", "m(Lr/A$B$N;)V");
      assertMethod(jaif, "C", "m(L" + pkgPath + "/Base$B$N;)V");
    } finally {
      deleteRecursively(packageDir);
    }
  }

  /**
   * A supertype that is a member type that cannot be loaded might declare or inherit any member
   * type, so a search for an inherited member type does not skip it. The classpath class {@code
   * Outer} declares a member type {@code N}, whose class file is missing. The stub class {@code
   * Outer.Inner} extends {@code N}, written as a simple, qualified, or fully qualified name, and
   * implements the stub interface {@code I}, which declares {@code Target}. The converter must not
   * resolve {@code Target}, written in the body of {@code Inner}, to {@code I.Target}.
   */
  @Test
  public void testInheritedMemberTypeSearchStopsAtUnloadableMemberTypeSupertype() throws Exception {
    String pkg = "org.checkerframework.framework.stub.unloadablesupertype";
    Path packageDir = testClassesDirectory(pkg);
    try {
      writeClassFiles(packageDir, pkg, "class Outer { public static class N {} }", "Outer");
      String pkgPath = pkg.replace('.', '/');
      for (String supertype : new String[] {"N", "Outer.N", pkg + ".Outer.N"}) {
        String jaif =
            convert(
                "package " + pkg + ";",
                "class Outer {",
                "  static class Inner extends " + supertype + " implements I {",
                "    void m(Target x) {}",
                "  }",
                "}",
                "interface I {",
                "  class Target {}",
                "}");
        assertNoMethod(jaif, "Outer$Inner", "m(L" + pkgPath + "/I$Target;)V");
        assertMethod(jaif, "Outer$Inner", "m(LTarget;)V");
      }
    } finally {
      deleteRecursively(packageDir);
    }
  }

  /**
   * A supertype whose name an import on demand makes available, but which the converter cannot
   * determine, might declare or inherit any member type, so a search for an inherited member type
   * does not skip it. The classpath class {@code Owner} declares a member type {@code N}, which
   * cannot be loaded because its superclass is not on the classpath. The stub class {@code C}
   * extends {@code Owner.N}, via {@code import ...*;}, and implements the stub interface {@code I},
   * which declares {@code Target}. The converter must not resolve {@code Target}, written in the
   * body of {@code C}, to {@code I.Target}.
   */
  @Test
  public void testInheritedMemberTypeSearchStopsAtUnloadableImportedSupertype() throws Exception {
    String pkg = "org.checkerframework.framework.stub.undeterminedsupertype";
    Path packageDir = testClassesDirectory(pkg);
    try {
      writeClassFiles(
          packageDir,
          pkg,
          "class Missing {} class Owner { public static class N extends Missing {} }",
          "Owner",
          "Owner$N");
      String jaif =
          convert(
              "package " + pkg + ";",
              "import " + pkg + ".*;",
              "class C extends Owner.N implements I {",
              "  void m(Target x) {}",
              "}",
              "interface I {",
              "  class Target {}",
              "}");
      String pkgPath = pkg.replace('.', '/');
      assertNoMethod(jaif, "C", "m(L" + pkgPath + "/I$Target;)V");
      assertMethod(jaif, "C", "m(LTarget;)V");
    } finally {
      deleteRecursively(packageDir);
    }
  }

  /**
   * As in {@link #testInheritedMemberTypeSearchStopsAtUnloadableImportedSupertype}, but the stub
   * file also declares {@code Owner}, without its member type {@code N}. The import on demand finds
   * the stub declaration of {@code Owner}, and the classpath class {@code Owner} declares {@code
   * N}, which cannot be loaded. The resolution of {@code Owner.N} yields its binary name, but the
   * converter must still treat that supertype as undetermined, not as absent, so it must not
   * resolve {@code Target}, written in the body of {@code C}, to {@code I.Target}. In the body of
   * {@code D}, which has no supertypes in the stub file, the descriptor of a method whose parameter
   * type is {@code Owner.N} uses the binary name.
   */
  @Test
  public void testInheritedMemberTypeSearchStopsAtUnloadableMemberOfImportedStubType()
      throws Exception {
    String pkg = "org.checkerframework.framework.stub.unloadablememberofimportedstub";
    Path packageDir = testClassesDirectory(pkg);
    try {
      writeClassFiles(
          packageDir,
          pkg,
          "class Missing {} class Owner { public static class N extends Missing {} }",
          "Owner",
          "Owner$N");
      String jaif =
          convert(
              "package q;",
              "import " + pkg + ".*;",
              "class C extends Owner.N implements I {",
              "  void m(Target x) {}",
              "}",
              "class D {",
              "  void n(Owner.N x) {}",
              "}",
              "interface I {",
              "  class Target {}",
              "}",
              "package " + pkg + ";",
              "public class Owner {}");
      String pkgPath = pkg.replace('.', '/');
      assertNoMethod(jaif, "C", "m(Lq/I$Target;)V");
      assertMethod(jaif, "C", "m(LTarget;)V");
      assertMethod(jaif, "D", "n(L" + pkgPath + "/Owner$N;)V");
    } finally {
      deleteRecursively(packageDir);
    }
  }

  /**
   * A qualified supertype name whose last identifier names a member type that the classpath
   * counterpart of a stub type declares, but that cannot be loaded, denotes that member type, so a
   * search for an inherited member type does not skip it. The classpath class {@code Outer}
   * declares {@code Edge}, which cannot be loaded because its superclass is not on the classpath.
   * The stub declaration of {@code Outer} omits {@code Edge}. A stub class {@code C} extends {@code
   * Outer.Edge}, written in the package of {@code Outer} or via {@code import ...*;}, and
   * implements the stub interface {@code I}, which declares {@code Target}. The converter must not
   * resolve {@code Target}, written in the body of {@code C}, to {@code I.Target}.
   */
  @Test
  public void testInheritedMemberTypeSearchStopsAtUnloadableMemberOfStubTypeSupertype()
      throws Exception {
    String pkg = "org.checkerframework.framework.stub.unloadablestubmembersupertype";
    Path packageDir = testClassesDirectory(pkg);
    try {
      writeClassFiles(
          packageDir,
          pkg,
          "class Missing {} class Outer { public static class Edge extends Missing {} }",
          "Outer",
          "Outer$Edge");
      String jaif =
          convert(
              "package " + pkg + ";",
              "class Outer {}",
              "class C extends Outer.Edge implements I {",
              "  void m(Target x) {}",
              "}",
              "interface I {",
              "  class Target {}",
              "}");
      String pkgPath = pkg.replace('.', '/');
      assertNoMethod(jaif, "C", "m(L" + pkgPath + "/I$Target;)V");
      assertMethod(jaif, "C", "m(LTarget;)V");

      jaif =
          convert(
              "package q;",
              "import " + pkg + ".*;",
              "class C extends Outer.Edge implements I {",
              "  void m(Target x) {}",
              "}",
              "interface I {",
              "  class Target {}",
              "}",
              "package " + pkg + ";",
              "public class Outer {}");
      assertNoMethod(jaif, "C", "m(Lq/I$Target;)V");
      assertMethod(jaif, "C", "m(LTarget;)V");
    } finally {
      deleteRecursively(packageDir);
    }
  }

  /**
   * A member type that the classpath counterpart of a stub type declares shadows a type of the same
   * name in an enclosing scope (JLS 6.4.1), even if the counterpart cannot be loaded because its
   * superclass is not on the classpath. The classpath class {@code A} extends {@code Missing},
   * which is not on the classpath, and declares {@code N}, {@code O}, whose class file is missing,
   * and the private member type {@code P}. The stub class {@code A} omits them, and the stub file
   * declares top-level classes of the same names. The stub class {@code Sub} extends {@code A} but
   * does not inherit {@code P}.
   */
  @Test
  public void testMemberTypeOfUnlinkableClasspathCounterpartShadowsTopLevelType() throws Exception {
    String pkg = "org.checkerframework.framework.stub.unlinkableshadows";
    Path packageDir = testClassesDirectory(pkg);
    try {
      writeClassFiles(
          packageDir,
          pkg,
          "class Missing {} class A extends Missing {"
              + " static class N {} static class O {} private static class P {} }",
          "A",
          "A$N",
          "A$P");
      String jaif =
          convert(
              "package " + pkg + ";",
              "class N {}",
              "class O {}",
              "class P {}",
              "class A {",
              "  void m(N x) {}",
              "  void n(O x) {}",
              "  void s(String x) {}",
              "}",
              "class Sub extends A {",
              "  void m(P x) {}",
              "}");
      String pkgPath = pkg.replace('.', '/');
      assertMethod(jaif, "A", "m(L" + pkgPath + "/A$N;)V");
      assertMethod(jaif, "A", "n(L" + pkgPath + "/A$O;)V");
      assertMethod(jaif, "A", "s(Ljava/lang/String;)V");
      assertMethod(jaif, "Sub", "m(L" + pkgPath + "/P;)V");
    } finally {
      deleteRecursively(packageDir);
    }
  }

  /**
   * An unrelated top-level class whose name contains {@code $} is not the owner that an import on
   * demand names. The classpath class {@code Outer$Base} declares {@code N}, whose class file is
   * missing. The stub class {@code Outer} has no member type {@code Base}, so {@code import
   * Outer.Base.*;} does not make {@code N} available, and a later import on demand supplies it. As
   * a control, {@code import Outer$Base.*;} does name the classpath class, so a later import does
   * not supply {@code N}.
   */
  @Test
  public void testOnDemandImportOwnerIsNotUnrelatedClassWithSameBinaryName() throws Exception {
    String pkg = "org.checkerframework.framework.stub.unrelatedimportowner";
    Path packageDir = testClassesDirectory(pkg);
    try {
      writeClassFiles(
          packageDir, pkg, "class Outer$Base { public static class N {} }", "Outer$Base");
      for (boolean namesClass : new boolean[] {false, true}) {
        String jaif =
            convert(
                "package q;",
                "import " + pkg + (namesClass ? ".Outer$Base.*;" : ".Outer.Base.*;"),
                "import r.*;",
                "class C {",
                "  void m(N x) {}",
                "}",
                "package " + pkg + ";",
                "public class Outer {}",
                "package r;",
                "public class N {}");
        assertMethod(jaif, "C", namesClass ? "m(LN;)V" : "m(Lr/N;)V");
      }
    } finally {
      deleteRecursively(packageDir);
    }
  }

  /**
   * A malformed class file that is unrelated to an import on demand does not keep a later import on
   * demand from supplying a name. The classpath class {@code Outer$Base} is top-level, and the file
   * {@code Outer$Base$N.class} is not a class file. No type is named {@code Outer.Base}, so {@code
   * import Outer.Base.*;} does not make {@code N} available. As controls, a later import does not
   * supply {@code N} if the malformed class might be a member type of the class {@code
   * Outer2.Base}, which cannot be loaded because its superclass is missing, or if it is a top-level
   * class of the package that the import names.
   */
  @Test
  public void testOnDemandImportIgnoresUnrelatedMalformedClass() throws Exception {
    String pkg = "org.checkerframework.framework.stub.malformedimport";
    Path packageDir = testClassesDirectory(pkg);
    try {
      writeClassFiles(
          packageDir,
          pkg,
          "class Missing {} class Outer$Base {}"
              + " class Outer2 { public static class Base extends Missing {} }",
          "Outer$Base",
          "Outer2",
          "Outer2$Base");
      for (String malformed : new String[] {"Outer$Base$N", "Outer2$Base$N", "N"}) {
        Files.write(
            packageDir.resolve(malformed + ".class"),
            "not a class file".getBytes(StandardCharsets.UTF_8));
      }
      for (String prefix : new String[] {pkg + ".Outer.Base", pkg + ".Outer2.Base", pkg}) {
        String jaif =
            convert(
                "package q;",
                "import " + prefix + ".*;",
                "import r.*;",
                "class C {",
                "  void m(N x) {}",
                "}",
                "package r;",
                "public class N {}");
        assertMethod(jaif, "C", prefix.endsWith(".Outer.Base") ? "m(Lr/N;)V" : "m(LN;)V");
      }
    } finally {
      deleteRecursively(packageDir);
    }
  }

  /**
   * A member type that the classpath counterpart of a stub type declares hides an inherited one,
   * even if the counterpart cannot be loaded because its superclass is not on the classpath. The
   * classpath class {@code A} declares {@code N} and extends {@code Missing}, which is not on the
   * classpath. The stub class {@code A} omits {@code N} and implements the stub interface {@code
   * I}, which declares {@code N}. The converter must resolve {@code N}, written in the body of
   * {@code A}, to {@code A.N} rather than to {@code I.N}.
   */
  @Test
  public void testUnlinkableClasspathCounterpartDoesNotYieldAnInheritedMemberType()
      throws Exception {
    String pkg = "org.checkerframework.framework.stub.unlinkablecounterpart";
    Path packageDir = testClassesDirectory(pkg);
    try {
      writeClassFiles(
          packageDir,
          pkg,
          "class Missing {} class A extends Missing { static class N {} }",
          "A",
          "A$N");
      String jaif =
          convert(
              "package " + pkg + ";",
              "class A implements I {",
              "  void m(N x) {}",
              "}",
              "interface I {",
              "  class N {}",
              "}");
      String pkgPath = pkg.replace('.', '/');
      assertNoMethod(jaif, "A", "m(L" + pkgPath + "/I$N;)V");
      assertMethod(jaif, "A", "m(L" + pkgPath + "/A$N;)V");
    } finally {
      deleteRecursively(packageDir);
    }
  }

  /**
   * A classpath counterpart that cannot be linked makes a member type of a later supertype
   * undetermined even if a subtype reaches the counterpart only through an intermediate stub type.
   * The classpath class {@code Bad} declares {@code N} and extends {@code Missing}, which is not on
   * the classpath. The stub class {@code Bad} omits {@code N}. The stub class {@code C} extends
   * {@code Middle}, which extends {@code Bad}, and implements {@code I}, which declares {@code N}.
   * The converter must not resolve {@code N}, written in the body of {@code C}, to {@code I.N},
   * whether or not an earlier search of {@code Middle}, for the class {@code First}, is cached.
   * Names for which no supertype yields a member type are still resolved.
   */
  @Test
  public void testUnlinkableIndirectSupertypeDoesNotYieldALaterInheritedMemberType()
      throws Exception {
    String pkg = "org.checkerframework.framework.stub.unlinkableindirect";
    Path packageDir = testClassesDirectory(pkg);
    try {
      writeClassFiles(
          packageDir,
          pkg,
          "class Missing {} class Bad extends Missing { public static class N {} }",
          "Bad",
          "Bad$N");
      String[] first = {"class First extends Middle {", "  void m(N x) {}", "}"};
      String[] rest = {
        "class C extends Middle implements I {",
        "  void m(N x) {}",
        "  void n(String x) {}",
        "}",
        "class Bad {}",
        "class Middle extends Bad {}",
        "interface I {",
        "  class N {}",
        "}"
      };
      for (boolean useFirst : new boolean[] {false, true}) {
        List<String> lines = new ArrayList<>();
        lines.add("package " + pkg + ";");
        if (useFirst) {
          lines.addAll(Arrays.asList(first));
        }
        lines.addAll(Arrays.asList(rest));
        String jaif = convert(lines.toArray(new String[0]));
        assertNoMethod(jaif, "C", "m(L" + pkg.replace('.', '/') + "/I$N;)V");
        assertMethod(jaif, "C", "m(LN;)V");
        assertMethod(jaif, "C", "n(Ljava/lang/String;)V");
      }
    } finally {
      deleteRecursively(packageDir);
    }
  }

  /**
   * A classpath counterpart that cannot be linked makes a member type that an enum inherits from
   * its implicit superclass undetermined. The classpath interface {@code Bad} declares {@code
   * EnumDesc} and extends {@code Missing}, which is not on the classpath. The stub interface {@code
   * Bad} omits {@code EnumDesc}, and the stub enum {@code E} implements {@code Bad}. The converter
   * must not resolve {@code EnumDesc}, written in the body of {@code E}, to {@code Enum.EnumDesc}.
   * As a control, it does so for the enum {@code F}, which implements no interface.
   */
  @Test
  public void testUnlinkableSuperinterfaceOfEnumDoesNotYieldEnumMemberType() throws Exception {
    String pkg = "org.checkerframework.framework.stub.unlinkableenum";
    Path packageDir = testClassesDirectory(pkg);
    try {
      writeClassFiles(
          packageDir,
          pkg,
          "interface Missing {} interface Bad extends Missing { class EnumDesc {} }",
          "Bad",
          "Bad$EnumDesc");
      String jaif =
          convert(
              "package " + pkg + ";",
              "interface Bad {}",
              "enum E implements Bad {",
              "  A;",
              "  void m(EnumDesc x) {}",
              "}",
              "enum F {",
              "  A;",
              "  void m(EnumDesc x) {}",
              "}");
      assertNoMethod(jaif, "E", "m(Ljava/lang/Enum$EnumDesc;)V");
      assertMethod(jaif, "E", "m(LEnumDesc;)V");
      assertMethod(jaif, "F", "m(Ljava/lang/Enum$EnumDesc;)V");
    } finally {
      deleteRecursively(packageDir);
    }
  }

  /**
   * A classpath counterpart of a stub member type whose declaring class is not on the classpath
   * cannot be confirmed to be that member type, but it might declare a member type that hides an
   * inherited one. The classpath class {@code Outer.Inner} declares {@code N}, but the class file
   * of {@code Outer} is missing. The stub class {@code Outer.Inner} omits {@code N} and implements
   * the stub interface {@code I}, which declares {@code N}. The converter must not resolve {@code
   * N}, written in the body of {@code Inner}, to {@code I.N}.
   */
  @Test
  public void testClasspathCounterpartWithMissingDeclaringClassDoesNotYieldInheritedMemberType()
      throws Exception {
    String pkg = "org.checkerframework.framework.stub.missingdeclaringclass";
    Path packageDir = testClassesDirectory(pkg);
    try {
      writeClassFiles(
          packageDir,
          pkg,
          "class Outer { static class Inner { static class N {} } }",
          "Outer$Inner",
          "Outer$Inner$N");
      String jaif =
          convert(
              "package " + pkg + ";",
              "class Outer {",
              "  static class Inner implements I {",
              "    void m(N x) {}",
              "  }",
              "}",
              "interface I {",
              "  class N {}",
              "}");
      String pkgPath = pkg.replace('.', '/');
      assertNoMethod(jaif, "Outer$Inner", "m(L" + pkgPath + "/I$N;)V");
      assertMethod(jaif, "Outer$Inner", "m(LN;)V");
    } finally {
      deleteRecursively(packageDir);
    }
  }

  /**
   * An unrelated top-level class is not the classpath counterpart of a stub member type, even if
   * neither it nor the counterpart of the enclosing type can be linked. The classpath classes
   * {@code Outer} and {@code Outer$Inner} are top-level and extend {@code Missing}, which is not on
   * the classpath. The stub class {@code Outer.Inner} implements the stub interface {@code I},
   * which declares {@code N}, so {@code N}, written in the body of {@code Inner}, is {@code I.N}.
   * As a control, the class file of {@code Outer2} lists a member type {@code Inner}, whose own
   * class file is missing and so might declare {@code N}, so {@code N} is unresolved.
   */
  @Test
  public void testUnlinkableTopLevelClassIsNotCounterpartOfMemberType() throws Exception {
    String pkg = "org.checkerframework.framework.stub.unlinkabletoplevel";
    Path packageDir = testClassesDirectory(pkg);
    try {
      writeClassFiles(
          packageDir,
          pkg,
          "class Missing {} class Outer extends Missing {} class Outer$Inner extends Missing {}"
              + " class Outer2$Inner extends Missing {}",
          "Outer",
          "Outer$Inner",
          "Outer2$Inner");
      writeClassFiles(
          packageDir,
          pkg,
          "class Missing {} class Outer2 extends Missing { static class Inner {} }",
          "Outer2");
      String jaif =
          convert(
              "package " + pkg + ";",
              "class Outer {",
              "  static class Inner implements I {",
              "    void m(N x) {}",
              "  }",
              "}",
              "class Outer2 {",
              "  static class Inner implements I {",
              "    void m(N x) {}",
              "  }",
              "}",
              "interface I {",
              "  class N {}",
              "}");
      assertMethod(jaif, "Outer$Inner", "m(L" + pkg.replace('.', '/') + "/I$N;)V");
      assertMethod(jaif, "Outer2$Inner", "m(LN;)V");
    } finally {
      deleteRecursively(packageDir);
    }
  }

  /**
   * A member type that a classpath class declares, but that cannot be loaded, is the type that its
   * simple name denotes via an import on demand of that class, so a later import on demand does not
   * supply the name. The classpath class {@code Owner} declares {@code N}, which cannot be loaded
   * because its superclass is not on the classpath. The stub file imports {@code Owner.*} and then
   * {@code r.*}, where {@code r} declares {@code N}.
   */
  @Test
  public void testUnloadableMemberTypeViaImportOnDemandIsNotSuppliedByLaterImport()
      throws Exception {
    String pkg = "org.checkerframework.framework.stub.unloadableondemand";
    Path packageDir = testClassesDirectory(pkg);
    try {
      writeClassFiles(
          packageDir,
          pkg,
          "class Missing {} class Owner { public static class N extends Missing {} }",
          "Owner",
          "Owner$N");
      String jaif =
          convert(
              "package q;",
              "import " + pkg + ".Owner.*;",
              "import r.*;",
              "class C {",
              "  void m(N x) {}",
              "}",
              "package r;",
              "public class N {}");
      assertNoMethod(jaif, "C", "m(Lr/N;)V");
      assertMethod(jaif, "C", "m(LN;)V");
    } finally {
      deleteRecursively(packageDir);
    }
  }

  /**
   * A member type that a classpath class declares, but that cannot be loaded, does not prevent a
   * later import on demand from supplying the name if the class file of the classpath class shows
   * that the member type is inaccessible to the import. The classpath class {@code Owner} declares
   * the private member type {@code N} and the package-private member type {@code O}, whose class
   * files are missing. The stub file imports {@code Owner.*} and then {@code r.*}, where {@code r}
   * declares {@code N} and {@code O}. An import in the package of {@code Owner} makes {@code O}
   * available, so there the name is unresolved.
   */
  @Test
  public void testInaccessibleUnloadableMemberTypeViaImportOnDemandIsSuppliedByLaterImport()
      throws Exception {
    String pkg = "org.checkerframework.framework.stub.inaccessibleunloadable";
    Path packageDir = testClassesDirectory(pkg);
    try {
      writeClassFiles(
          packageDir,
          pkg,
          "public class Owner { private static class N {} static class O {} }",
          "Owner");
      String jaif =
          convert(
              "package q;",
              "import " + pkg + ".Owner.*;",
              "import r.*;",
              "class C {",
              "  void m(N x) {}",
              "  void n(O x) {}",
              "}",
              "package " + pkg + ";",
              "class D {",
              "  void m(N x) {}",
              "  void n(O x) {}",
              "}",
              "package r;",
              "public class N {}",
              "public class O {}");
      assertMethod(jaif, "C", "m(Lr/N;)V");
      assertMethod(jaif, "C", "n(Lr/O;)V");
      assertMethod(jaif, "D", "m(Lr/N;)V");
      assertNoMethod(jaif, "D", "n(Lr/O;)V");
      assertMethod(jaif, "D", "n(LO;)V");
    } finally {
      deleteRecursively(packageDir);
    }
  }

  /**
   * If a stub member type omits its access modifier and its classpath counterpart cannot be loaded,
   * then the class file of the classpath class that declares the member type determines whether an
   * import on demand makes the member type available. The classpath class {@code Owner} declares
   * the private member type {@code N}, the package-private member type {@code O}, and the public
   * member type {@code P}, whose class files are missing. The stub file declares all three without
   * a modifier, and it imports {@code Owner.*} and then {@code r.*}, where {@code r} declares types
   * of the same names. Only an accessible member type of {@code Owner} shadows the type in {@code
   * r}.
   */
  @Test
  public void testImportOnDemandOfStubMemberTypeUsesUnloadableCounterpartFlags() throws Exception {
    String pkg = "org.checkerframework.framework.stub.unloadableimportflags";
    Path packageDir = testClassesDirectory(pkg);
    try {
      writeClassFiles(
          packageDir,
          pkg,
          "public class Owner {"
              + " private static class N {} static class O {} public static class P {} }",
          "Owner");
      String jaif =
          convert(
              "package q;",
              "import " + pkg + ".Owner.*;",
              "import r.*;",
              "class C {",
              "  void m(N x) {}",
              "  void n(O x) {}",
              "  void p(P x) {}",
              "}",
              "package " + pkg + ";",
              "public class Owner {",
              "  class N {}",
              "  class O {}",
              "  class P {}",
              "}",
              "class D {",
              "  void n(O x) {}",
              "}",
              "package r;",
              "public class N {}",
              "public class O {}",
              "public class P {}");
      String ownerDescriptor = "L" + pkg.replace('.', '/') + "/Owner$";
      assertMethod(jaif, "C", "m(Lr/N;)V");
      assertMethod(jaif, "C", "n(Lr/O;)V");
      assertMethod(jaif, "C", "p(" + ownerDescriptor + "P;)V");
      assertMethod(jaif, "D", "n(" + ownerDescriptor + "O;)V");
    } finally {
      deleteRecursively(packageDir);
    }
  }

  /**
   * As for {@link #testInaccessibleUnloadableMemberTypeViaImportOnDemandIsSuppliedByLaterImport},
   * but the class files of the member types of {@code Owner} are too new for this JVM, rather than
   * missing. As a control, a public top-level class {@code T} whose class file is too new is
   * available via an import on demand, so a later import on demand does not supply its name.
   */
  @Test
  public void testInaccessibleTooNewMemberTypeViaImportOnDemandIsSuppliedByLaterImport()
      throws Exception {
    String pkg = "org.checkerframework.framework.stub.inaccessibletoonew";
    Path packageDir = testClassesDirectory(pkg);
    try {
      writeClassFiles(
          packageDir,
          pkg,
          "public class Owner { private static class N {} static class O {} }",
          "Owner",
          "Owner$N",
          "Owner$O");
      writeClassFiles(packageDir, pkg, "public class T {}", "T");
      for (String className : new String[] {"Owner$N", "Owner$O", "T"}) {
        makeClassFileVersionUnsupported(packageDir.resolve(className + ".class"));
      }
      String jaif =
          convert(
              "package q;",
              "import " + pkg + ".Owner.*;",
              "import " + pkg + ".*;",
              "import r.*;",
              "class C {",
              "  void m(N x) {}",
              "  void n(O x) {}",
              "  void t(T x) {}",
              "}",
              "package " + pkg + ";",
              "class D {",
              "  void m(N x) {}",
              "  void n(O x) {}",
              "}",
              "package r;",
              "public class N {}",
              "public class O {}",
              "public class T {}");
      assertMethod(jaif, "C", "m(Lr/N;)V");
      assertMethod(jaif, "C", "n(Lr/O;)V");
      assertNoMethod(jaif, "C", "t(Lr/T;)V");
      assertMethod(jaif, "C", "t(LT;)V");
      assertMethod(jaif, "D", "m(Lr/N;)V");
      assertNoMethod(jaif, "D", "n(Lr/O;)V");
      assertMethod(jaif, "D", "n(LO;)V");
    } finally {
      deleteRecursively(packageDir);
    }
  }

  /**
   * A classpath member type is not the counterpart of a top-level stub class that has the same
   * binary name, even if the class that declares the member type is missing. The classpath class
   * {@code Outer.Inner}, whose class file {@code Outer$Inner} lists the member type {@code N}, is
   * unrelated to the top-level stub class {@code Outer$Inner}. So {@code N}, written in the body of
   * the stub class, names the top-level class {@code N}.
   */
  @Test
  public void testMemberTypeWithMissingDeclaringClassIsNotCounterpartOfTopLevelClass()
      throws Exception {
    String pkg = "org.checkerframework.framework.stub.dollartoplevel";
    Path packageDir = testClassesDirectory(pkg);
    try {
      writeClassFiles(
          packageDir,
          pkg,
          "class Outer { static class Inner { static class N {} } }",
          "Outer$Inner",
          "Outer$Inner$N");
      String jaif =
          convert(
              "package " + pkg + ";", "class N {}", "class Outer$Inner {", "  void m(N x) {}", "}");
      String pkgPath = pkg.replace('.', '/');
      assertNoMethod(jaif, "Outer$Inner", "m(L" + pkgPath + "/Outer$Inner$N;)V");
      assertMethod(jaif, "Outer$Inner", "m(L" + pkgPath + "/N;)V");
    } finally {
      deleteRecursively(packageDir);
    }
  }

  /**
   * The {@code @Target} of an unrelated top-level annotation interface {@code C$N} is not that of
   * the member annotation interface {@code C.N}. The classpath class {@code C} declares {@code N}
   * and cannot be linked, because its superclass is not on the classpath, and the class file named
   * {@code C$N} is that of the unrelated annotation interface. A name that denotes the top-level
   * annotation interface does use its {@code @Target}, whichever name is converted first.
   */
  @Test
  public void testTargetOfUnrelatedTopLevelAnnotationIsNotUsed() throws Exception {
    String pkg = "org.checkerframework.framework.stub.unrelatedtarget";
    Path packageDir = testClassesDirectory(pkg);
    try {
      writeClassFiles(
          packageDir, pkg, "class Missing {} class C extends Missing { @interface N {} }", "C");
      writeClassFiles(
          packageDir,
          pkg,
          "@java.lang.annotation.Target(java.lang.annotation.ElementType.TYPE_USE)"
              + " @interface C$N {}",
          "C$N");
      String topLevelName = pkg + ".C$N";
      String memberField = "  @N String f;";
      String topLevelField = "  @" + topLevelName + " String g;";
      for (String[] fields :
          new String[][] {{memberField, topLevelField}, {topLevelField, memberField}}) {
        AScene scene = sceneOfStub("package " + pkg + ";", "class C {", fields[0], fields[1], "}");
        AClass c = scene.classes.get(pkg + ".C");
        AField f = c.fields.get("f");
        Assert.assertNotNull("@N was not recorded on the field", f.lookup("N"));
        Assert.assertNull("@N was recorded on the type", f.type.lookup("N"));
        AField g = c.fields.get("g");
        Assert.assertNull("@C$N was recorded on the field", g.lookup(topLevelName));
        Assert.assertNotNull("@C$N was not recorded on the type", g.type.lookup(topLevelName));
      }
    } finally {
      deleteRecursively(packageDir);
    }
  }

  /**
   * The member types of an unrelated top-level class {@code A$N} are not those of the member type
   * {@code A.N}. The classpath class {@code A} declares {@code N}, but the class file named {@code
   * A$N} is that of the unrelated class, which cannot be loaded because its superclass is not on
   * the classpath, and which declares {@code X}.
   */
  @Test
  public void testMemberTypeOfUnrelatedUnloadableTopLevelClassIsNotUsed() throws Exception {
    String pkg = "org.checkerframework.framework.stub.unrelatedunloadable";
    Path packageDir = testClassesDirectory(pkg);
    try {
      writeClassFiles(packageDir, pkg, "class A { static class N {} }", "A");
      writeClassFiles(
          packageDir,
          pkg,
          "class Missing {} class A$N extends Missing { static class X {} }",
          "A$N",
          "A$N$X");
      String jaif =
          convert(
              "package " + pkg + ";", "class A {", "  void m(N x) {}", "  void n(N.X x) {}", "}");
      String prefix = "L" + pkg.replace('.', '/') + "/";
      assertMethod(jaif, "A", "m(" + prefix + "A$N;)V");
      // The converter emits `A.n`, with the unresolved name.
      assertMethod(jaif, "A", "n(LN/X;)V");
    } finally {
      deleteRecursively(packageDir);
    }
  }

  /**
   * A top-level class whose binary name is that of a member type is not that member type. The
   * classpath class {@code A} cannot be linked, and its class file lists the member type {@code N}.
   * The class file {@code A$N} is that of an unrelated top-level class, which inherits {@code X}
   * from {@code I}. The converter cannot tell which member types {@code A.N} has, so it leaves
   * {@code N.X} unresolved rather than resolving it to {@code I.X}.
   */
  @Test
  public void testUnrelatedClassIsNotMemberTypeOfUnlinkableClass() throws Exception {
    String pkg = "org.checkerframework.framework.stub.unrelatedmember";
    Path packageDir = testClassesDirectory(pkg);
    try {
      writeClassFiles(
          packageDir,
          pkg,
          "interface I { class X {} } class A$N implements I {}",
          "I",
          "I$X",
          "A$N");
      writeClassFiles(
          packageDir, pkg, "class Missing {} class A extends Missing { static class N {} }", "A");
      String jaif =
          convert(
              "package " + pkg + ";", //
              "class A {",
              "  void m(N.X x) {}",
              "  void n(N x) {}",
              "}");
      String pkgPath = pkg.replace('.', '/');
      assertNoMethod(jaif, "A", "m(L" + pkgPath + "/I$X;)V");
      assertMethod(jaif, "A", "m(LN/X;)V");
      assertMethod(jaif, "A", "n(L" + pkgPath + "/A$N;)V");
    } finally {
      deleteRecursively(packageDir);
    }
  }

  /**
   * If the classpath counterpart of a stub type cannot be linked, then a class with the binary name
   * of a member type of it is that member type only if its class file says so. The classpath
   * classes {@code Owner} and {@code Other} extend {@code Missing}, which is not on the classpath.
   * {@code Owner$N} is an unrelated top-level class, so {@code import r.*;} supplies {@code
   * Owner.N}. As a control, {@code Other} declares {@code N}, so the import does not supply {@code
   * Other.N}.
   */
  @Test
  public void testOnDemandImportOfUnlinkableTypeDoesNotUseUnrelatedClass() throws Exception {
    String pkg = "org.checkerframework.framework.stub.unlinkableunrelated";
    Path packageDir = testClassesDirectory(pkg);
    try {
      writeClassFiles(
          packageDir,
          pkg,
          "class Missing {} class Owner extends Missing {} class Owner$N {}"
              + " class Other extends Missing { public static class N {} }",
          "Owner",
          "Owner$N",
          "Other",
          "Other$N");
      String jaif =
          convert(
              "package q;",
              "import " + pkg + ".*;",
              "import r.*;",
              "class C {",
              "  void m(Owner.N x) {}",
              "  void n(Other.N x) {}",
              "}",
              "package " + pkg + ";",
              "public class Owner {}",
              "public class Other {}",
              "package r;",
              "public class Owner {",
              "  public static class N {}",
              "}",
              "public class Other {",
              "  public static class N {}",
              "}");
      String pkgPath = pkg.replace('.', '/');
      assertNoMethod(jaif, "C", "m(L" + pkgPath + "/Owner$N;)V");
      assertMethod(jaif, "C", "m(Lr/Owner$N;)V");
      assertMethod(jaif, "C", "n(L" + pkgPath + "/Other$N;)V");
    } finally {
      deleteRecursively(packageDir);
    }
  }

  /**
   * A package-qualified supertype name denotes the classpath class whose owner chain it spells, not
   * a stub type that merely has the same binary name. The classpath class {@code A.B.C} inherits
   * {@code X} from {@code I}. The stub file declares a top-level class {@code A$B} whose member
   * type {@code C}, which has the binary name of {@code A.B.C}, declares its own {@code X}. A stub
   * class {@code D} extends {@code A.B.C}, written as a fully qualified name.
   */
  @Test
  public void testPackageQualifiedSupertypeIsNotUnrelatedStubTypeWithSameBinaryName()
      throws Exception {
    String pkg = "org.checkerframework.framework.stub.qualifiedsupertypeidentity";
    Path packageDir = testClassesDirectory(pkg);
    try {
      writeClassFiles(
          packageDir,
          pkg,
          "interface I { class X {} }"
              + " class A { static class B { static class C implements I {} } }",
          "I",
          "I$X",
          "A",
          "A$B",
          "A$B$C");
      String jaif =
          convert(
              "package " + pkg + ";",
              "class D extends " + pkg + ".A.B.C {",
              "  void m(X x) {}",
              "}",
              "class A$B {",
              "  static class C {",
              "    static class X {}",
              "  }",
              "}");
      String pkgPath = pkg.replace('.', '/');
      assertMethod(jaif, "D", "m(L" + pkgPath + "/I$X;)V");
    } finally {
      deleteRecursively(packageDir);
    }
  }

  /**
   * A supertype name whose binary name is a guess, because an identifier names no member type, is
   * undetermined, not absent, if a class with that binary name exists but its class file cannot be
   * read, and the conversion does not abort. The stub class {@code Outer} omits the member type
   * {@code Owner} of its classpath counterpart, and {@code Owner} declares no {@code Bad}, so the
   * binary name of the supertype {@code Owner.Bad} of {@code Outer.C} is guessed to be {@code
   * Outer$Owner$Bad}. A top-level class has that binary name, but its class file is too new. The
   * converter must not resolve {@code Target}, written in the body of {@code C}, to {@code
   * Outer.Target}.
   */
  @Test
  public void testSupertypeWithGuessedBinaryNameOfTooNewClass() throws Exception {
    String pkg = "org.checkerframework.framework.stub.toonewguessedsupertype";
    Path packageDir = testClassesDirectory(pkg);
    try {
      writeClassFiles(
          packageDir,
          pkg,
          "class Outer { static class Owner {} } class Outer$Owner$Bad {}",
          "Outer",
          "Outer$Owner",
          "Outer$Owner$Bad");
      makeClassFileVersionUnsupported(packageDir.resolve("Outer$Owner$Bad.class"));
      String jaif =
          convert(
              "package " + pkg + ";",
              "class Outer {",
              "  class Target {}",
              "  class C extends Owner.Bad {",
              "    void m(Target x) {}",
              "  }",
              "}");
      assertNoMethod(jaif, "Outer$C", "m(L" + pkg.replace('.', '/') + "/Outer$Target;)V");
      // The converter emits `Outer.C.m`, with the unresolved name.
      assertMethod(jaif, "Outer$C", "m(LTarget;)V");
    } finally {
      deleteRecursively(packageDir);
    }
  }

  /**
   * The converter resolves a name to a member type that a classpath class declares even if another
   * member type of that class cannot be loaded. The stub class {@code C} extends the classpath
   * class {@code B}, whose member type {@code X} declares member types {@code Y} and {@code N}. The
   * converter cannot read the member types of {@code X}, because the superclass of {@code N} is not
   * on the classpath. It loads {@code B$X$Y} by its binary name instead, and resolves {@code X.Y},
   * written in the body of {@code C}, to it.
   */
  @Test
  public void testMemberTypeOfClassWithUnloadableMemberType() throws Exception {
    String pkg = "org.checkerframework.framework.stub.unloadablesibling";
    Path packageDir = testClassesDirectory(pkg);
    try {
      writeClassFiles(
          packageDir,
          pkg,
          "class Missing {}"
              + " class B { public static class X {"
              + " public static class Y {} public static class N extends Missing {} } }",
          "B",
          "B$X",
          "B$X$Y",
          "B$X$N");
      String jaif =
          convert(
              "package " + pkg + ";", //
              "class C extends B {",
              "  void m(X.Y y) {}",
              "}");
      assertMethod(jaif, "C", "m(Lorg/checkerframework/framework/stub/unloadablesibling/B$X$Y;)V");
    } finally {
      deleteRecursively(packageDir);
    }
  }

  /**
   * The converter resolves a name to a member type that a stub class inherits from a classpath
   * class, even if another member type of that classpath class cannot be loaded. The stub class
   * {@code C} extends the classpath class {@code B}, which declares member types {@code X} and
   * {@code N}. The converter cannot read the member types of {@code B}, because the superclass of
   * {@code N} is not on the classpath. It loads {@code B$X} by its binary name instead, and
   * resolves {@code X}, written in the body of {@code C}, to it.
   */
  @Test
  public void testInheritedMemberTypeOfClassWithUnloadableMemberType() throws Exception {
    String pkg = "org.checkerframework.framework.stub.unloadableinherited";
    Path packageDir = testClassesDirectory(pkg);
    try {
      writeClassFiles(
          packageDir,
          pkg,
          "class Missing {}"
              + " class B { public static class X {} public static class N extends Missing {} }",
          "B",
          "B$X",
          "B$N");
      String jaif =
          convert(
              "package " + pkg + ";", //
              "class C extends B {",
              "  void m(X x) {}",
              "}");
      assertMethod(jaif, "C", "m(Lorg/checkerframework/framework/stub/unloadableinherited/B$X;)V");
    } finally {
      deleteRecursively(packageDir);
    }
  }

  /**
   * A member type of a classpath class that cannot be loaded still has the member types that its
   * class file lists. The classpath class {@code Outer} declares {@code Inner}, which cannot be
   * loaded because its superclass is not on the classpath, and which declares {@code Deep}. The
   * converter resolves {@code Outer.Inner} and {@code Outer.Inner.Deep}, written in the package of
   * {@code Outer} and as fully qualified names. {@code Inner} does not declare {@code Other}, but
   * it might inherit a member type {@code Other} from its superclass, so the converter must not
   * resolve {@code Outer.Inner.Other} to the unrelated top-level class {@code Outer$Inner$Other}.
   */
  @Test
  public void testMemberTypeOfUnloadableMemberType() throws Exception {
    String pkg = "org.checkerframework.framework.stub.unloadableowner";
    Path packageDir = testClassesDirectory(pkg);
    try {
      writeClassFiles(
          packageDir,
          pkg,
          "class Missing {}"
              + " class Outer { public static class Inner extends Missing {"
              + " public static class Deep {} } }"
              + " class Outer$Inner$Other {}",
          "Outer",
          "Outer$Inner",
          "Outer$Inner$Deep",
          "Outer$Inner$Other");
      String jaif =
          convert(
              "package " + pkg + ";",
              "class C {",
              "  void m(Outer.Inner.Deep x) {}",
              "  void n(" + pkg + ".Outer.Inner.Deep x) {}",
              "  void o(Outer.Inner x) {}",
              "  void p(" + pkg + ".Outer.Inner x) {}",
              "  void q(Outer.Inner.Other x) {}",
              "}");
      String pkgPath = pkg.replace('.', '/');
      assertMethod(jaif, "C", "m(L" + pkgPath + "/Outer$Inner$Deep;)V");
      assertMethod(jaif, "C", "n(L" + pkgPath + "/Outer$Inner$Deep;)V");
      assertMethod(jaif, "C", "o(L" + pkgPath + "/Outer$Inner;)V");
      assertMethod(jaif, "C", "p(L" + pkgPath + "/Outer$Inner;)V");
      assertNoMethod(jaif, "C", "q(L" + pkgPath + "/Outer$Inner$Other;)V");
      assertMethod(jaif, "C", "q(LOuter/Inner/Other;)V");

      // The stub file also declares `Outer`.
      jaif =
          convert(
              "package " + pkg + ";",
              "class C {",
              "  void m(Outer.Inner.Deep x) {}",
              "  void q(Outer.Inner.Other x) {}",
              "}",
              "class Outer {",
              "  void r(Inner.Deep x) {}",
              "  void s(Inner.Other x) {}",
              "}");
      assertMethod(jaif, "C", "m(L" + pkgPath + "/Outer$Inner$Deep;)V");
      assertNoMethod(jaif, "C", "q(L" + pkgPath + "/Outer$Inner$Other;)V");
      assertMethod(jaif, "C", "q(LOuter/Inner/Other;)V");
      assertMethod(jaif, "Outer", "r(L" + pkgPath + "/Outer$Inner$Deep;)V");
      assertNoMethod(jaif, "Outer", "s(L" + pkgPath + "/Outer$Inner$Other;)V");
      assertMethod(jaif, "Outer", "s(LInner/Other;)V");
    } finally {
      deleteRecursively(packageDir);
    }
  }

  /**
   * A member type that cannot be loaded, but whose access flags the class file of its declaring
   * class records, does not stop the search for an inherited member type if those flags show that
   * it is not accessible where the name is written, as in {@link
   * #testQualifiedNameOfInheritedMemberTypeAccessibleAtUseSite}. The classpath class {@code
   * BothInners} extends {@code Base} and implements {@code I}. {@code Base} declares a
   * package-private member type {@code Inner}, whose class file is missing, and {@code I} declares
   * a member type {@code Inner}. In package {@code q}, {@code BothInners.Inner} names {@code
   * I.Inner}, whether or not the stub file declares {@code Base}. In the package of {@code Base},
   * where {@code Base.Inner} is accessible, the converter cannot tell whether the name is
   * ambiguous, so it must not resolve the name to {@code I.Inner}.
   */
  @Test
  public void testInaccessibleUnloadableMemberTypeDoesNotStopSearch() throws Exception {
    String pkg = "org.checkerframework.framework.stub.unloadableaccess";
    Path packageDir = testClassesDirectory(pkg);
    try {
      writeClassFiles(
          packageDir,
          pkg,
          "public class BothInners extends Base implements I {}"
              + " class Base { static class Inner {} }"
              + " interface I { class Inner {} }",
          "BothInners",
          "Base",
          "I",
          "I$Inner");
      String pkgPath = pkg.replace('.', '/');
      String jaif =
          convert(
              "package q;",
              "import " + pkg + ".*;",
              "class C {",
              "  void m(BothInners.Inner x) {}",
              "}");
      assertMethod(jaif, "C", "m(L" + pkgPath + "/I$Inner;)V");

      jaif =
          convert(
              "package q;",
              "import " + pkg + ".*;",
              "class C {",
              "  void m(BothInners.Inner x) {}",
              "}",
              "package " + pkg + ";",
              "class Base {}");
      assertMethod(jaif, "C", "m(L" + pkgPath + "/I$Inner;)V");

      jaif =
          convert(
              "package " + pkg + ";", //
              "class C {",
              "  void m(BothInners.Inner x) {}",
              "}");
      assertNoMethod(jaif, "C", "m(L" + pkgPath + "/I$Inner;)V");
      assertMethod(jaif, "C", "m(LBothInners/Inner;)V");
    } finally {
      deleteRecursively(packageDir);
    }
  }

  /**
   * A class whose declaring class cannot be read is not a top-level class, and checking whether it
   * is one does not stop the conversion. The class file of {@code Host} is too new for this JVM,
   * but the class {@code Host$N} that it declares can be loaded. The fully qualified name {@code
   * Host$N} has a prefix that names {@code Host$N}, but that prefix does not name a top-level
   * class.
   */
  @Test
  public void testPrefixWhoseDeclaringClassIsTooNew() throws Exception {
    String pkg = "org.checkerframework.framework.stub.toonewhost";
    Path packageDir = testClassesDirectory(pkg);
    try {
      // A top-level class in the package `Host$N`, which a prefix that wrongly named a top-level
      // class `Host$N` would hide.
      String targetPkg = pkg + ".Host$N";
      // Compile `Target` first:  javac rejects a package whose name is that of a class on the
      // classpath.
      writeClassFiles(
          testClassesDirectory(targetPkg), targetPkg, "public class Target {}", "Target");
      writeClassFiles(packageDir, pkg, "class Host { static class N {} }", "Host", "Host$N");
      makeClassFileVersionUnsupported(packageDir.resolve("Host.class"));
      String jaif =
          convert(
              "package q;",
              "import " + targetPkg + ".Target;",
              "class C {",
              "  void m(" + pkg + ".Host$N x) {}",
              "  void n(Target x) {}",
              "  void o(" + pkg + ".Host.N x) {}",
              "  void p(" + pkg + ".Host.Other x) {}",
              "}");
      String pkgPath = pkg.replace('.', '/');
      assertMethod(jaif, "C", "m(L" + pkgPath + "/Host$N;)V");
      assertMethod(jaif, "C", "n(L" + targetPkg.replace('.', '/') + "/Target;)V");
      // The class file of `Host` lists its member type `N`, which can be loaded.
      assertMethod(jaif, "C", "o(L" + pkgPath + "/Host$N;)V");
      // `Host` might inherit a member type `Other`, so the name is unresolved.
      assertMethod(jaif, "C", "p(L" + pkgPath + "/Host/Other;)V");
    } finally {
      deleteRecursively(packageDir);
    }
  }

  /**
   * As in {@link #testPrefixWhoseDeclaringClassIsTooNew}, but the class file that is too new is
   * that of a top-level class {@code Host$Gen}, whose name contains {@code $}. Its class file shows
   * that it is a top-level class, so the converter finds its member type {@code N}.
   */
  @Test
  public void testTooNewTopLevelClassWhoseNameContainsDollar() throws Exception {
    String pkg = "org.checkerframework.framework.stub.toonewdollar";
    Path packageDir = testClassesDirectory(pkg);
    try {
      writeClassFiles(
          packageDir, pkg, "class Host$Gen { static class N {} }", "Host$Gen", "Host$Gen$N");
      makeClassFileVersionUnsupported(packageDir.resolve("Host$Gen.class"));
      String jaif =
          convert("package q;", "class C {", "  void m(" + pkg + ".Host$Gen.N x) {}", "}");
      assertMethod(jaif, "C", "m(L" + pkg.replace('.', '/') + "/Host$Gen$N;)V");
    } finally {
      deleteRecursively(packageDir);
    }
  }

  /**
   * As in {@link #testPrefixWhoseDeclaringClassIsTooNew}, but the name {@code Host.N} is written in
   * the package of {@code Host} or is made available by an import on demand of that package.
   */
  @Test
  public void testTooNewClassInCurrentPackageOrOnDemandImport() throws Exception {
    String pkg = "org.checkerframework.framework.stub.toonewcontext";
    Path packageDir = testClassesDirectory(pkg);
    try {
      writeClassFiles(
          packageDir, pkg, "public class Host { public static class N {} }", "Host", "Host$N");
      makeClassFileVersionUnsupported(packageDir.resolve("Host.class"));
      String expected = "m(L" + pkg.replace('.', '/') + "/Host$N;)V";
      String samePackage =
          convert("package " + pkg + ";", "class C {", "  void m(Host.N x) {}", "}");
      assertMethod(samePackage, "C", expected);
      String onDemand =
          convert("package q;", "import " + pkg + ".*;", "class D {", "  void m(Host.N x) {}", "}");
      assertMethod(onDemand, "D", expected);
    } finally {
      deleteRecursively(packageDir);
    }
  }

  /**
   * The class file of {@code Host}, which is too new for this JVM, lists a member type {@code N},
   * but the class file {@code Host$N} on the classpath is that of an unrelated top-level class. The
   * converter does not resolve {@code Host.N} to that class.
   */
  @Test
  public void testTooNewOwnerWithUnrelatedClassOfMemberBinaryName() throws Exception {
    String pkg = "org.checkerframework.framework.stub.toonewunrelated";
    Path packageDir = testClassesDirectory(pkg);
    try {
      writeClassFiles(packageDir, pkg, "class Host { static class N {} }", "Host");
      makeClassFileVersionUnsupported(packageDir.resolve("Host.class"));
      writeClassFiles(packageDir, pkg, "class Host$N {}", "Host$N");
      String jaif = convert("package q;", "class C {", "  void m(" + pkg + ".Host.N x) {}", "}");
      String pkgPath = pkg.replace('.', '/');
      assertNoMethod(jaif, "C", "m(L" + pkgPath + "/Host$N;)V");
      assertMethod(jaif, "C", "m(L" + pkgPath + "/Host/N;)V");
    } finally {
      deleteRecursively(packageDir);
    }
  }

  /**
   * A supertype name whose binary name is a guess, because the stub declaration of {@code B}
   * declares no member type {@code Missing}, does not denote an unrelated top-level class {@code
   * B$Missing}, whether that class can be read or its class file is too new for this JVM.
   */
  @Test
  public void testGuessedSupertypeIsNotLoaded() throws Exception {
    for (boolean tooNew : new boolean[] {false, true}) {
      String pkg = "org.checkerframework.framework.stub.guessedsuper" + (tooNew ? "toonew" : "");
      Path packageDir = testClassesDirectory(pkg);
      try {
        writeClassFiles(
            packageDir,
            pkg,
            "class B$Missing { public static class Marker {} }",
            "B$Missing",
            "B$Missing$Marker");
        if (tooNew) {
          makeClassFileVersionUnsupported(packageDir.resolve("B$Missing.class"));
        }
        String jaif =
            convert(
                "package " + pkg + ";",
                "class B {}",
                "class C extends B.Missing {",
                "  void m(Marker x) {}",
                "}");
        assertNoMethod(jaif, "C", "m(L" + pkg.replace('.', '/') + "/B$Missing$Marker;)V");
        Assert.assertTrue(jaif, jaif.contains("method m("));
      } finally {
        deleteRecursively(packageDir);
      }
    }
  }

  /**
   * The class file of a top-level class that is too new for this JVM lists the member types that
   * the class declares and shows that the class is top-level, whether the name of the class is
   * written in its own package, supplied by an import on demand, or fully qualified, and whether or
   * not the name of the class contains {@code $}. The class files of the top-level classes {@code
   * Host} and {@code Host$Gen} are too new, but the classes {@code Host$N} and {@code Host$Gen$N}
   * that they declare can be loaded.
   */
  @Test
  public void testMemberTypeOfTooNewClassInEachScope() throws Exception {
    String pkg = "org.checkerframework.framework.stub.toonewhostscopes";
    Path packageDir = testClassesDirectory(pkg);
    try {
      writeClassFiles(
          packageDir, pkg, "public class Host { public static class N {} }", "Host", "Host$N");
      writeClassFiles(
          packageDir,
          pkg,
          "public class Host$Gen { public static class N {} }",
          "Host$Gen",
          "Host$Gen$N");
      makeClassFileVersionUnsupported(packageDir.resolve("Host.class"));
      makeClassFileVersionUnsupported(packageDir.resolve("Host$Gen.class"));
      String pkgPath = pkg.replace('.', '/');
      String jaif =
          convert(
              "package q;",
              "import " + pkg + ".*;",
              "class D {",
              "  void m(Host.N x) {}",
              "  void n(Host$Gen.N x) {}",
              "  void o(" + pkg + ".Host$Gen.N x) {}",
              "}",
              "package " + pkg + ";",
              "class C {",
              "  void m(Host.N x) {}",
              "  void n(Host$Gen.N x) {}",
              "}");
      assertMethod(jaif, "D", "m(L" + pkgPath + "/Host$N;)V");
      assertMethod(jaif, "D", "n(L" + pkgPath + "/Host$Gen$N;)V");
      assertMethod(jaif, "D", "o(L" + pkgPath + "/Host$Gen$N;)V");
      assertMethod(jaif, "C", "m(L" + pkgPath + "/Host$N;)V");
      assertMethod(jaif, "C", "n(L" + pkgPath + "/Host$Gen$N;)V");
    } finally {
      deleteRecursively(packageDir);
    }
  }

  /**
   * A class that has the binary name of a member type that a class whose class file is too new
   * lists, but that is an unrelated top-level class, is not that member type. The class file of
   * {@code Owner} is too new for this JVM, and it lists a member type {@code N}, whose class file
   * is missing. The unrelated top-level class {@code Owner$N} inherits {@code X} from {@code Base},
   * but the member type {@code Owner.N} might not, so the name {@code Owner.N.X} is unresolved.
   */
  @Test
  public void testUnrelatedClassWithBinaryNameOfMemberTypeOfTooNewClass() throws Exception {
    String pkg = "org.checkerframework.framework.stub.toonewownerunrelated";
    Path packageDir = testClassesDirectory(pkg);
    try {
      writeClassFiles(packageDir, pkg, "public class Owner { public static class N {} }", "Owner");
      writeClassFiles(
          packageDir,
          pkg,
          "public class Owner$N extends Base {} class Base { public static class X {} }",
          "Owner$N",
          "Base",
          "Base$X");
      makeClassFileVersionUnsupported(packageDir.resolve("Owner.class"));
      String pkgPath = pkg.replace('.', '/');
      String jaif =
          convert(
              "package q;",
              "class D {",
              "  void m(" + pkg + ".Owner.N.X x) {}",
              "}",
              "package " + pkg + ";",
              "class C {",
              "  void m(Owner.N.X x) {}",
              "}");
      assertNoMethod(jaif, "D", "m(L" + pkgPath + "/Base$X;)V");
      assertMethod(jaif, "D", "m(L" + pkgPath + "/Owner/N/X;)V");
      assertNoMethod(jaif, "C", "m(L" + pkgPath + "/Base$X;)V");
      assertMethod(jaif, "C", "m(LOwner/N/X;)V");
    } finally {
      deleteRecursively(packageDir);
    }
  }

  /**
   * A member type that the stub file declares without an access modifier, and whose class file
   * cannot be loaded, has the access flags that the class file of the classpath counterpart of its
   * declaring type lists. The classpath class {@code Base} declares a protected member type {@code
   * N}, which cannot be loaded because its superclass is not on the classpath; the stub file omits
   * the access modifier of {@code N}. Written in another package, {@code Sub.N} denotes the public
   * {@code I.N}, as in {@link #testUnloadableProtectedMemberTypeIsFallback}.
   */
  @Test
  public void testStubMemberTypeWithoutModifierUsesUnloadableCounterpartFlags() throws Exception {
    String pkg = "org.checkerframework.framework.stub.unloadablestubprotected";
    Path packageDir = testClassesDirectory(pkg);
    try {
      writeClassFiles(
          packageDir,
          pkg,
          "public class Sub extends Base implements I {}"
              + " class Missing {}"
              + " class Base { protected static class N extends Missing {} }"
              + " interface I { class N {} }",
          "Sub",
          "Base",
          "Base$N",
          "I",
          "I$N");
      String pkgPath = pkg.replace('.', '/');
      String jaif =
          convert(
              "package q;",
              "import " + pkg + ".*;",
              "class C {",
              "  void m(Sub.N x) {}",
              "}",
              "package " + pkg + ";",
              "class Base {",
              "  static class N {}",
              "}");
      assertNoMethod(jaif, "C", "m(L" + pkgPath + "/Base$N;)V");
      assertMethod(jaif, "C", "m(L" + pkgPath + "/I$N;)V");
    } finally {
      deleteRecursively(packageDir);
    }
  }

  /**
   * As in {@link #testInheritedMemberTypeOfClassWithUnloadableMemberType}, but the class file of
   * the member type {@code N} is too new for this JVM, so reading the member types of {@code B}
   * throws an {@link UnsupportedClassVersionError}. The converter loads {@code B$X} by its binary
   * name instead. If the class file of {@code B$X} is too new as well, then the converter cannot
   * tell whether {@code B} declares {@code X}, so it must not resolve {@code X} to {@code I.X}, a
   * member type of another supertype of {@code C}. (Each case uses its own package, because the JVM
   * does not reload a class that it has loaded.)
   */
  @Test
  public void testInheritedMemberTypeOfClassWithTooNewMemberType() throws Exception {
    for (boolean xTooNew : new boolean[] {false, true}) {
      String pkg = "org.checkerframework.framework.stub.toonewsibling" + (xTooNew ? "x" : "");
      Path packageDir = testClassesDirectory(pkg);
      try {
        writeClassFiles(
            packageDir,
            pkg,
            "class B { public static class X {} public static class N {} }"
                + " interface I { class X {} }",
            "B",
            "B$X",
            "B$N",
            "I",
            "I$X");
        makeClassFileVersionUnsupported(packageDir.resolve("B$N.class"));
        if (xTooNew) {
          makeClassFileVersionUnsupported(packageDir.resolve("B$X.class"));
        }
        String jaif =
            convert(
                "package " + pkg + ";", //
                "import " + pkg + ".*;",
                "class C extends B implements I {",
                "  void m(X x) {}",
                "}");
        String pkgPath = pkg.replace('.', '/');
        if (xTooNew) {
          assertNoMethod(jaif, "C", "m(L" + pkgPath + "/B$X;)V");
          assertNoMethod(jaif, "C", "m(L" + pkgPath + "/I$X;)V");
          // The converter emits `C.m`, with the unresolved name.
          assertMethod(jaif, "C", "m(LX;)V");
        } else {
          assertMethod(jaif, "C", "m(L" + pkgPath + "/B$X;)V");
        }
      } finally {
        deleteRecursively(packageDir);
      }
    }
  }

  /**
   * The converter does not resolve a name to a top-level class whose name contains {@code $} when
   * it cannot read the member types of a classpath class. The stub class {@code C} extends the
   * classpath class {@code B}, whose member type {@code X} implements {@code I}, which declares a
   * member type {@code Y}. The converter cannot read the member types of {@code X}: the class file
   * of {@code X} is deleted after {@code X} is loaded, and the superclass of its member type {@code
   * N} is not on the classpath. So it cannot tell whether {@code X} declares {@code Y}. It must
   * resolve {@code X.Y} neither to {@code I.Y} nor to the top-level class {@code B$X$Y}, whose
   * binary name is that of a member type {@code Y} of {@code B.X}. The stub file writes the name as
   * {@code X.Y} in the body of {@code C}, qualified by {@code C} and by {@code C}'s fully qualified
   * name, and as {@code X.Y} via {@code import B.*;} in the body of {@code D}. A later {@code
   * import E.*;} makes available another member type {@code X}, which declares a member type {@code
   * Y}, but {@code import B.*;} determines what {@code X} names, so the converter must not resolve
   * {@code X.Y} to {@code E.X.Y} either. The converter leaves each name unresolved and writes it in
   * the JAIF as the stub file writes it.
   */
  @Test
  public void testUndeterminedMemberTypeIsNotTopLevelClassWithDollar() throws Exception {
    String pkg = "org.checkerframework.framework.stub.dollarname";
    Path packageDir = testClassesDirectory(pkg);
    try {
      writeClassFiles(
          packageDir,
          pkg,
          "class Missing {}"
              + " interface I { class Y {} }"
              + " class B { public static class X implements I {"
              + " public static class N extends Missing {} } }"
              + " class B$X$Y {}"
              + " class E { public static class X { public static class Y {} } }",
          "B",
          "B$X",
          "B$X$N",
          "I",
          "I$Y",
          "B$X$Y",
          "E",
          "E$X",
          "E$X$Y");
      // Load `X`, then delete its class file, so that its InnerClasses attribute cannot be read.
      Class.forName(pkg + ".B$X", false, ToIndexFileConverter.class.getClassLoader());
      Files.delete(packageDir.resolve("B$X.class"));
      String jaif =
          convert(
              "package " + pkg + ";",
              "import " + pkg + ".B.*;",
              "import " + pkg + ".E.*;",
              "class C extends B {",
              "  void m(X.Y y) {}",
              "  void qualified(C.X.Y y) {}",
              "  void fullyQualified(" + pkg + ".C.X.Y y) {}",
              "}",
              "class D {",
              "  void imported(X.Y y) {}",
              "}");
      String pkgPath = pkg.replace('.', '/');
      for (String className : new String[] {"C", "D"}) {
        for (String method : new String[] {"m", "qualified", "fullyQualified", "imported"}) {
          assertNoMethod(jaif, className, method + "(L" + pkgPath + "/B$X$Y;)V");
          assertNoMethod(jaif, className, method + "(L" + pkgPath + "/I$Y;)V");
          assertNoMethod(jaif, className, method + "(L" + pkgPath + "/E$X$Y;)V");
        }
      }
      assertMethod(jaif, "C", "m(LX/Y;)V");
      assertMethod(jaif, "C", "qualified(LC/X/Y;)V");
      assertMethod(jaif, "C", "fullyQualified(L" + pkgPath + "/C/X/Y;)V");
      assertMethod(jaif, "D", "imported(LX/Y;)V");
    } finally {
      deleteRecursively(packageDir);
    }
  }

  /**
   * Via an import on demand of a package, a qualified name whose first identifier names a top-level
   * type of the package on the classpath can name a member type that the top-level type inherits.
   */
  @Test
  public void testOnDemandImportOfPackageWithInheritedMemberType() throws Exception {
    String jaif =
        convert(
            "package q;",
            "import java.util.*;",
            "class C {",
            "  void m(AbstractMap.Entry e) {}",
            "  void n(AbstractMap.SimpleEntry e) {}",
            "}");
    assertMethod(jaif, "C", "m(Ljava/util/Map$Entry;)V");
    assertMethod(jaif, "C", "n(Ljava/util/AbstractMap$SimpleEntry;)V");
  }

  /**
   * A qualified name can name a member type that a classpath type inherits, whether the qualifying
   * type is imported by a single-type import, written as a fully qualified name, or in the current
   * package.
   */
  @Test
  public void testQualifiedNameOfInheritedClasspathMemberType() throws Exception {
    String jaif =
        convert(
            "package q;",
            "import java.util.AbstractMap;",
            "class C {",
            "  void m(AbstractMap.Entry e) {}",
            "  void n(java.util.AbstractMap.Entry e) {}",
            "  void o(AbstractMap.SimpleEntry e) {}",
            "}");
    assertMethod(jaif, "C", "m(Ljava/util/Map$Entry;)V");
    assertMethod(jaif, "C", "n(Ljava/util/Map$Entry;)V");
    assertMethod(jaif, "C", "o(Ljava/util/AbstractMap$SimpleEntry;)V");

    jaif =
        convert(
            "package java.util;",
            "class C {",
            "  void m(AbstractMap.Entry e) {}",
            "  void n(AbstractMap.SimpleEntry e) {}",
            "}");
    assertMethod(jaif, "C", "m(Ljava/util/Map$Entry;)V");
    assertMethod(jaif, "C", "n(Ljava/util/AbstractMap$SimpleEntry;)V");
  }

  /**
   * An inherited member type that a qualified name names must be accessible where the name is
   * written. {@code inheritancea.BothInners} inherits {@code Inner} from {@code inheritancea.Base},
   * where it is package-private, and from {@code inheritanceb.I}.
   */
  @Test
  public void testQualifiedNameOfInheritedMemberTypeAccessibleAtUseSite() throws Exception {
    String jaif =
        convert(
            "package q;",
            "import org.checkerframework.framework.stub.inheritancea.*;",
            "class C {",
            "  void m(BothInners.Inner x) {}",
            "}");
    assertMethod(jaif, "C", "m(Lorg/checkerframework/framework/stub/inheritanceb/I$Inner;)V");

    jaif =
        convert(
            "package org.checkerframework.framework.stub.inheritancea;",
            "class C {",
            "  void m(BothInners.Inner x) {}",
            "}");
    assertMethod(jaif, "C", "m(Lorg/checkerframework/framework/stub/inheritancea/Base$Inner;)V");
  }

  /**
   * An inherited member type that a static import imports must be accessible where the import is
   * written. If it is not, then the static import makes available an accessible member type of
   * another supertype. This holds whether {@code BothInners} is only on the classpath or the stub
   * file also declares it, without its inherited member types.
   */
  @Test
  public void testStaticImportOfInheritedMemberTypeAccessibleAtImport() throws Exception {
    String[] importDecls = {
      "import static org.checkerframework.framework.stub.inheritancea.BothInners.Inner;",
      "import static org.checkerframework.framework.stub.inheritancea.BothInners.*;"
    };
    String[][] ownerStubs = {
      {},
      {
        "package org.checkerframework.framework.stub.inheritancea;",
        "public class BothInners extends Base",
        "    implements org.checkerframework.framework.stub.inheritanceb.I {}"
      }
    };
    for (String importDecl : importDecls) {
      for (String[] ownerStub : ownerStubs) {
        List<String> lines = new ArrayList<>();
        Collections.addAll(
            lines, "package q;", importDecl, "class C {", "  void m(Inner x) {}", "}");
        Collections.addAll(lines, ownerStub);
        String jaif = convert(lines.toArray(new String[0]));
        assertMethod(jaif, "C", "m(Lorg/checkerframework/framework/stub/inheritanceb/I$Inner;)V");

        lines = new ArrayList<>();
        Collections.addAll(
            lines,
            "package org.checkerframework.framework.stub.inheritancea;",
            importDecl,
            "class C {",
            "  void m(Inner x) {}",
            "}");
        // The owner's declaration is in the same package, so omit its package declaration.
        for (int i = 1; i < ownerStub.length; i++) {
          lines.add(ownerStub[i]);
        }
        jaif = convert(lines.toArray(new String[0]));
        assertMethod(
            jaif, "C", "m(Lorg/checkerframework/framework/stub/inheritancea/Base$Inner;)V");
      }
    }
  }

  /**
   * A static import makes available a static member type that the imported type inherits from one
   * supertype, even if another supertype declares a member type of the same name that is not
   * static. This holds whether the stub file or the classpath declares the types.
   */
  @Test
  public void testStaticImportSkipsInheritedNonStaticMemberType() throws Exception {
    String[] importDecls = {"import static p.B.X;", "import static p.B.*;"};
    for (String importDecl : importDecls) {
      String jaif =
          convert(
              "package p;",
              "public class A {",
              "  public class X {}",
              "}",
              "public interface I {",
              "  public static class X {}",
              "}",
              "public class B extends A implements I {}",
              "package q;",
              importDecl,
              "class C {",
              "  void m(X x) {}",
              "}");
      assertMethod(jaif, "C", "m(Lp/I$X;)V");
    }

    String pkg = "org.checkerframework.framework.stub.staticimportnonstatic";
    Path packageDir = testClassesDirectory(pkg);
    try {
      writeClassFiles(
          packageDir,
          pkg,
          "public class B extends A implements I {}"
              + " class A { public class X {} }"
              + " interface I { class X {} }",
          "A",
          "A$X",
          "B",
          "I",
          "I$X");
      String internalPkg = pkg.replace('.', '/');
      for (String importDecl : new String[] {"import static B.X;", "import static B.*;"}) {
        String jaif =
            convert(
                "package " + pkg + ";",
                importDecl.replace("B.", pkg + ".B."),
                "class C {",
                "  void m(X x) {}",
                "}");
        assertMethod(jaif, "C", "m(L" + internalPkg + "/I$X;)V");
      }
    } finally {
      deleteRecursively(packageDir);
    }
  }

  /**
   * If whether a simple name denotes an inherited member type cannot be determined, then the
   * converter does not read the {@code @Target} from a definition, in the input JAIF file, of an
   * unrelated annotation interface with that simple name. The superclass {@code Base} of the stub
   * class {@code C} has a class file that is too new for this JVM.
   */
  @Test
  public void testUndeterminedNameDoesNotUseDefinitionWithSameSimpleName() throws Exception {
    String pkg = "org.checkerframework.framework.stub.undeterminedjaifalias";
    Path packageDir = testClassesDirectory(pkg);
    try {
      writeClassFiles(packageDir, pkg, "public class Base {}", "Base");
      makeClassFileVersionUnsupported(packageDir.resolve("Base.class"));
      AField f =
          fieldOfStubWithDefs(
              new String[] {
                "package q:", "annotation @N: @java.lang.annotation.Target(value={TYPE_USE})"
              },
              "package p;",
              "class C extends " + pkg + ".Base {",
              "  @N String f;",
              "}");
      Assert.assertNotNull("@N was not recorded on the field", f.lookup("N"));
      Assert.assertNull("@N was recorded on the type", f.type.lookup("N"));
    } finally {
      deleteRecursively(packageDir);
    }
  }

  /**
   * A first identifier that contains {@code $} and that names, in the current package, only a
   * member annotation interface that the input JAIF file defines does not shadow a type that an
   * import on demand makes available.
   */
  @Test
  public void testJaifSamePackageDollarNameDoesNotShadowImportOnDemand() throws Exception {
    String jaif =
        convertWithDefs(
            new String[] {"package p:", "annotation @Outer$A:"},
            "package p;",
            "import r.*;",
            "class C {",
            "  void m(Outer$A x) {}",
            "}",
            "package r;",
            "public class Outer$A {}");
    assertMethod(jaif, "C", "m(Lr/Outer$A;)V");
  }

  /**
   * A class on the classpath whose binary name is that of a member annotation interface that the
   * input JAIF file defines, but that is not that member type, prevents a static import from
   * treating the definition as a member type. The classpath class {@code Outer} declares no member
   * type {@code String}, and the top-level annotation interface {@code Outer$String} is on the
   * classpath.
   */
  @Test
  public void testStaticImportDoesNotTreatTopLevelClassAsJaifMember() throws Exception {
    String pkg = "org.checkerframework.framework.stub.jaifnonmember";
    Path packageDir = testClassesDirectory(pkg);
    try {
      writeClassFiles(
          packageDir,
          pkg,
          "public class Outer {} @interface Outer$String {}",
          "Outer",
          "Outer$String");
      String[] importDecls = {
        "import static " + pkg + ".Outer.String;", "import static " + pkg + ".Outer.*;"
      };
      for (String importDecl : importDecls) {
        String jaif =
            convertWithDefs(
                new String[] {"package " + pkg + ":", "annotation @Outer$String:"},
                "package p;",
                importDecl,
                "class C {",
                "  void m(String s) {}",
                "}");
        assertNoMethod(jaif, "C", "m(L" + pkg.replace('.', '/') + "/Outer$String;)V");
        assertMethod(jaif, "C", "m(Ljava/lang/String;)V");
      }
    } finally {
      deleteRecursively(packageDir);
    }
  }

  /**
   * A type that the stub file declares and whose binary name is that of a member annotation
   * interface that the input JAIF file defines, but that is not that member type, prevents a static
   * import from treating the definition as a member type. The stub file declares {@code q.Outer},
   * without members, and the top-level annotation interface {@code q.Outer$String}. As a control,
   * the definition is that of a member type if the stub file does not declare {@code
   * q.Outer$String}.
   */
  @Test
  public void testStaticImportDoesNotTreatTopLevelStubTypeAsJaifMember() throws Exception {
    for (String importDecl :
        new String[] {"import static q.Outer.String;", "import static q.Outer.*;"}) {
      for (boolean declareTopLevel : new boolean[] {true, false}) {
        String jaif =
            convertWithDefs(
                new String[] {"package q:", "annotation @Outer$String:"},
                "package p;",
                importDecl,
                "class C {",
                "  void m(String s) {}",
                "}",
                "package q;",
                "public class Outer {}",
                declareTopLevel ? "public @interface Outer$String {}" : "");
        assertMethod(
            jaif, "C", declareTopLevel ? "m(Ljava/lang/String;)V" : "m(Lq/Outer$String;)V");
      }
    }
  }

  /**
   * A static import uses the definition, in the input JAIF file, of a member annotation interface
   * that a class on the classpath declares but that cannot be loaded. The class file of {@code
   * Holder} lists the member type {@code A}, whose class file is absent.
   */
  @Test
  public void testStaticImportOfUnloadableJaifMember() throws Exception {
    String pkg = "org.checkerframework.framework.stub.unloadablejaifmember";
    Path packageDir = testClassesDirectory(pkg);
    try {
      writeClassFiles(
          packageDir, pkg, "public class Holder { public static @interface A {} }", "Holder");
      for (String imported : new String[] {"*", "A"}) {
        AField f =
            fieldOfStubWithDefs(
                new String[] {
                  "package " + pkg + ":",
                  "annotation @Holder$A: @java.lang.annotation.Target(value={TYPE_USE})"
                },
                "package p;",
                "import static " + pkg + ".Holder." + imported + ";",
                "class C {",
                "  @A String f;",
                "}");
        Assert.assertNotNull(imported + ": @A was not recorded on the type", f.type.lookup("A"));
        Assert.assertNull(imported + ": @A was recorded on the field", f.lookup("A"));
      }
    } finally {
      deleteRecursively(packageDir);
    }
  }

  /**
   * A static import on demand from a class whose class file exists but that cannot be loaded, and
   * that the stub file does not declare, might make available a member type that shadows a type in
   * {@code java.lang}. The classpath class {@code Owner} cannot be loaded, because its superclass
   * is not on the classpath.
   */
  @Test
  public void testStaticImportFromUnloadableOwnerIsUndetermined() throws Exception {
    String pkg = "org.checkerframework.framework.stub.unloadablestaticowner";
    Path packageDir = testClassesDirectory(pkg);
    try {
      writeClassFiles(
          packageDir,
          pkg,
          "class Missing {} public class Owner extends Missing { public static class String {} }",
          "Owner");
      String jaif =
          convert(
              "package p;",
              "import static " + pkg + ".Owner.*;",
              "class C {",
              "  void m(String s) {}",
              "}");
      assertMethodNamed(jaif, "C", "m");
      assertNoMethod(jaif, "C", "m(Ljava/lang/String;)V");
    } finally {
      deleteRecursively(packageDir);
    }
  }

  /**
   * Converts a stub file, using annotation definitions from a JAIF file, and returns the JAIF that
   * results.
   *
   * @param jaifLines the lines of the JAIF file that holds the annotation definitions
   * @param stubFileLines the lines of the stub file
   * @return the JAIF that results from converting the stub file
   */
  private static String convertWithDefs(String[] jaifLines, String... stubFileLines)
      throws Exception {
    AScene scene = new AScene();
    Map<String, AnnotationDef> annotationDefs =
        IndexFileParser.parseString(
            String.join(System.lineSeparator(), jaifLines) + System.lineSeparator(),
            "convertWithDefs",
            scene);
    return convert(scene, annotationDefs, stubFileLines);
  }

  /**
   * A binary name that only the input JAIF file defines, such as {@code p.Map$Entry}, does not
   * establish that a type {@code p.Map} exists. So it does not take precedence over a type that an
   * import on demand makes available.
   */
  @Test
  public void testJaifBinaryNameDoesNotOverrideImportOnDemand() throws Exception {
    String jaif =
        convertWithDefs(
            new String[] {"package p:", "annotation @Map$Entry:"},
            "package p;",
            "import java.util.*;",
            "class C {",
            "  void m(Map.Entry e) {}",
            "}");
    assertMethod(jaif, "C", "m(Ljava/util/Map$Entry;)V");
  }

  /**
   * A binary name that only the input JAIF file defines, such as {@code q.Foo$Bar}, does not
   * establish that an import on demand makes available a type whose simple name is {@code Foo$Bar}:
   * the binary name might be that of a member type {@code Bar} of {@code q.Foo}. So it does not
   * take precedence over a top-level type {@code Foo$Bar} that another import on demand makes
   * available.
   */
  @Test
  public void testJaifBinaryNameDoesNotDetermineImportOnDemand() throws Exception {
    String jaif =
        convertWithDefs(
            new String[] {"package q:", "annotation @Foo$Bar:"},
            "package p;",
            "import q.*;",
            "import org.checkerframework.framework.stub.dollar.*;",
            "class C {",
            "  void m(Foo$Bar x) {}",
            "}");
    assertMethod(jaif, "C", "m(Lorg/checkerframework/framework/stub/dollar/Foo$Bar;)V");
  }

  /**
   * A binary name that only the input JAIF file defines, such as {@code p.q$A}, does not take
   * precedence over a type that the stub file declares and whose fully qualified name is the name
   * as written, such as {@code q.A}.
   */
  @Test
  public void testJaifBinaryNameDoesNotOverrideStubDeclaredFullyQualifiedName() throws Exception {
    String jaif =
        convertWithDefs(
            new String[] {"package p:", "annotation @q$A:"},
            "package p;",
            "class C {",
            "  void m(q.A x) {}",
            "}",
            "package q;",
            "public class A {}");
    assertMethod(jaif, "C", "m(Lq/A;)V");
  }

  /**
   * A binary name that only the input JAIF file defines, such as {@code x.q$A}, does not establish
   * that an import on demand {@code import x.*;} makes available a type {@code q}, so it does not
   * take precedence over a type that the stub file declares and whose fully qualified name is the
   * name as written, such as {@code q.A}.
   */
  @Test
  public void testJaifBinaryNameViaImportOnDemandDoesNotOverrideStubDeclaredFullyQualifiedName()
      throws Exception {
    String jaif =
        convertWithDefs(
            new String[] {"package x:", "annotation @q$A:"},
            "package p;",
            "import x.*;",
            "class C {",
            "  void m(q.A a) {}",
            "}",
            "package q;",
            "public class A {}");
    assertMethod(jaif, "C", "m(Lq/A;)V");
  }

  /**
   * A binary name that only the input JAIF file defines, such as {@code p.java$util$List}, does not
   * take precedence over a class on the classpath whose fully qualified name is the name as
   * written, such as {@code java.util.List}.
   */
  @Test
  public void testJaifBinaryNameDoesNotOverrideClasspathFullyQualifiedName() throws Exception {
    String jaif =
        convertWithDefs(
            new String[] {"package p:", "annotation @java$util$List:"},
            "package p;",
            "class C {",
            "  void m(java.util.List x) {}",
            "}");
    assertMethod(jaif, "C", "m(Ljava/util/List;)V");
  }

  /**
   * A supertype that cannot be linked makes a member type that a static import imports
   * undetermined, as it does for a qualified name. The classpath class {@code Owner} extends {@code
   * B} and implements {@code I}, which declares {@code X}. The stub class {@code B} extends the
   * stub class {@code Bad}, whose classpath counterpart extends {@code Missing}, which is not on
   * the classpath, so {@code Bad} might inherit a member type {@code X}. The converter must not
   * resolve {@code X} to {@code I.X}. As a control, it does so if the stub file declares neither
   * {@code B} nor {@code Bad}.
   */
  @Test
  public void testStaticImportThroughUnlinkableSupertypeIsUndetermined() throws Exception {
    String pkg = "org.checkerframework.framework.stub.unlinkablestaticimport";
    Path packageDir = testClassesDirectory(pkg);
    try {
      writeClassFiles(
          packageDir,
          pkg,
          "class Missing {}"
              + " class Bad extends Missing {}"
              + " class B {}"
              + " interface I { class X {} }"
              + " public class Owner extends B implements I {}",
          "Bad",
          "B",
          "I",
          "I$X",
          "Owner");
      String[][] importAndTypes = {
        {"import static " + pkg + ".Owner.X;", "X"},
        {"import static " + pkg + ".Owner.*;", "X"},
        {"", pkg + ".Owner.X"}
      };
      String resolvedMethod = "m(L" + pkg.replace('.', '/') + "/I$X;)V";
      for (String[] importAndType : importAndTypes) {
        String[] stub = {
          "package p;",
          importAndType[0],
          "class C {",
          "  void m(" + importAndType[1] + " x) {}",
          "}"
        };
        assertMethod(convert(stub), "C", resolvedMethod);

        List<String> stubWithB = new ArrayList<>(Arrays.asList(stub));
        stubWithB.add("package " + pkg + ";");
        stubWithB.add("class B extends Bad {}");
        stubWithB.add("class Bad {}");
        String jaif = convert(stubWithB.toArray(new String[0]));
        assertMethodNamed(jaif, "C", "m");
        assertNoMethod(jaif, "C", resolvedMethod);
      }
    } finally {
      deleteRecursively(packageDir);
    }
  }

  /**
   * A single-static-import {@code Outer.A} does not import an unrelated top-level annotation
   * interface {@code Outer$A}, so the converter does not use that annotation interface's definition
   * in the input JAIF file. As a control, the converter uses the definition of {@code Absent$A},
   * which has no class file, because nothing contradicts that it is the member {@code Absent.A}.
   */
  @Test
  public void testSingleStaticImportDoesNotUseDefinitionOfTopLevelDollarAnnotation()
      throws Exception {
    String pkg = "org.checkerframework.framework.stub.dollarannotation";
    Path packageDir = testClassesDirectory(pkg);
    try {
      writeClassFiles(packageDir, pkg, "@interface Outer$A {}", "Outer$A");
      for (String owner : new String[] {"Outer", "Absent"}) {
        AField f =
            fieldOfStubWithDefs(
                new String[] {
                  "package " + pkg + ":",
                  "annotation @" + owner + "$A: @java.lang.annotation.Target(value={TYPE_USE})"
                },
                "package p;",
                "import static " + pkg + "." + owner + ".A;",
                "class C {",
                "  @A String f;",
                "}");
        boolean isMember = owner.equals("Absent");
        Assert.assertEquals(
            owner + ": whether @A was recorded on the type", isMember, f.type.lookup("A") != null);
        Assert.assertEquals(
            owner + ": whether @A was recorded on the field", !isMember, f.lookup("A") != null);
      }
    } finally {
      deleteRecursively(packageDir);
    }
  }

  /**
   * The name {@code Outer.A.N} does not denote a member type of an unrelated top-level class {@code
   * Outer$A}, so the converter does not use the definition of {@code Outer$A$N} in the input JAIF
   * file, whether or not {@code Outer$A$N} can be loaded. As a control, the converter uses the
   * definition of {@code Absent$A$N}, because no class file contradicts that it is the member type
   * {@code Absent.A.N}.
   */
  @Test
  public void testDottedNameDoesNotUseDefinitionOfMemberOfTopLevelDollarClass() throws Exception {
    for (boolean loadable : new boolean[] {false, true}) {
      // Use a different package each time, because the class loader retains the classes it loads.
      String pkg =
          "org.checkerframework.framework.stub.dollarowner"
              + (loadable ? "loadable" : "unloadable");
      Path packageDir = testClassesDirectory(pkg);
      try {
        writeClassFiles(
            packageDir,
            pkg,
            "public class Outer$A { public @interface N {} }",
            loadable ? new String[] {"Outer$A", "Outer$A$N"} : new String[] {"Outer$A"});
        for (String owner : new String[] {"Outer", "Absent"}) {
          String ownerName = pkg + "." + owner + ".A";
          // Each element is an import declaration and the name of the annotation.
          for (String[] use :
              new String[][] {
                {"import " + ownerName + ".N;", "N"},
                {"import " + ownerName + ".*;", "N"},
                {"import " + ownerName + ";", "A.N"},
                {"", ownerName + ".N"}
              }) {
            String name = use[1];
            AField f =
                fieldOfStubWithDefs(
                    new String[] {
                      "package " + pkg + ":",
                      "annotation @"
                          + owner
                          + "$A$N: @java.lang.annotation.Target(value={TYPE_USE})"
                    },
                    "package p;",
                    use[0],
                    "class C {",
                    "  @" + name + " String f;",
                    "}");
            boolean isMember = owner.equals("Absent");
            String description = "loadable=" + loadable + ", " + use[0] + " @" + name;
            Assert.assertEquals(
                description + ": whether the annotation was recorded on the type",
                isMember,
                f.type.lookup(name) != null);
            Assert.assertEquals(
                description + ": whether the annotation was recorded on the field",
                !isMember,
                f.lookup(name) != null);
          }
        }
      } finally {
        deleteRecursively(packageDir);
      }
    }
  }

  /**
   * A top-level type of the stub file whose name contains {@code $}, such as {@code Outer$Base}, is
   * not the type {@code Outer.Base} that a static import imports from. As a control, it is the type
   * {@code Outer$Base} that a static import imports from.
   */
  @Test
  public void testStubTopLevelDollarTypeIsNotStaticImportOwner() throws Exception {
    for (String imported : new String[] {"*", "String"}) {
      for (String owner : new String[] {"Outer.Base", "Outer$Base"}) {
        String jaif =
            convert(
                "package r;",
                "import static p." + owner + "." + imported + ";",
                "class C {",
                "  void m(String x) {}",
                "}",
                "package p;",
                "public class Outer {}",
                "public class Outer$Base {",
                "  public static class String {}",
                "}");
        assertMethod(
            jaif,
            "C",
            owner.equals("Outer$Base") ? "m(Lp/Outer$Base$String;)V" : "m(Ljava/lang/String;)V");
      }
    }
  }

  /**
   * A static import does not import a member type that is not accessible to the import, even if the
   * member type cannot be loaded, because the class file of the class that declares the member type
   * records its access flags. As a control, whether the import makes available an accessible member
   * type that cannot be loaded is undetermined.
   */
  @Test
  public void testStaticImportOfInaccessibleUnloadableMemberType() throws Exception {
    String pkg = "org.checkerframework.framework.stub.inaccessiblestaticunloadable";
    Path packageDir = testClassesDirectory(pkg);
    try {
      writeClassFiles(
          packageDir,
          pkg,
          "public class Owner {"
              + " private static class String {}"
              + " static class Integer {}"
              + " public static class Long {} }",
          "Owner");
      for (String[] imports :
          new String[][] {
            {"import static " + pkg + ".Owner.*;"},
            {
              "import static " + pkg + ".Owner.String;",
              "import static " + pkg + ".Owner.Integer;",
              "import static " + pkg + ".Owner.Long;"
            }
          }) {
        String jaif =
            convert(
                "package p;",
                String.join(System.lineSeparator(), imports),
                "class C {",
                "  void m(String x) {}",
                "  void n(Integer x) {}",
                "  void o(Long x) {}",
                "}");
        assertMethod(jaif, "C", "m(Ljava/lang/String;)V");
        assertMethod(jaif, "C", "n(Ljava/lang/Integer;)V");
        assertMethodNamed(jaif, "C", "o");
        assertNoMethod(jaif, "C", "o(Ljava/lang/Long;)V");
      }
    } finally {
      deleteRecursively(packageDir);
    }
  }

  /**
   * A top-level type of the stub file, {@code Holder$Mid}, is not the type {@code Holder.Mid} that
   * a static import imports from, where the classpath class {@code Holder} declares {@code Mid} and
   * the stub declaration of {@code Holder} omits it.
   */
  @Test
  public void testStubTopLevelDollarTypeIsNotClasspathStaticImportOwner() throws Exception {
    String pkg = "org.checkerframework.framework.stub.staticclasspathowner";
    Path packageDir = testClassesDirectory(pkg);
    try {
      writeClassFiles(
          packageDir,
          pkg,
          "public class Holder { public static class Mid {} }",
          "Holder",
          "Holder$Mid");
      for (String imported : new String[] {"*", "String"}) {
        String jaif =
            convert(
                "package q;",
                "import static " + pkg + ".Holder.Mid." + imported + ";",
                "class C {",
                "  void m(String x) {}",
                "}",
                "package " + pkg + ";",
                "public class Holder {}",
                "public class Holder$Mid {",
                "  public static class String {}",
                "}");
        assertMethod(jaif, "C", "m(Ljava/lang/String;)V");
      }
    } finally {
      deleteRecursively(packageDir);
    }
  }

  /**
   * A static import from a class that cannot be linked, because its superclass is not on the
   * classpath, does not stop the conversion. The class files show which member types are accessible
   * and static, whether or not the member types can be loaded.
   */
  @Test
  public void testStaticImportFromUnlinkableStubOwner() throws Exception {
    for (boolean loadable : new boolean[] {false, true}) {
      // Use a different package each time, because the class loader retains the classes it loads.
      String pkg =
          "org.checkerframework.framework.stub.unlinkablestaticowner"
              + (loadable ? "loadable" : "unloadable");
      Path packageDir = testClassesDirectory(pkg);
      try {
        List<String> classNames = new ArrayList<>(Arrays.asList("Owner"));
        if (loadable) {
          Collections.addAll(classNames, "Owner$String", "Owner$Integer", "Owner$Long");
        }
        writeClassFiles(
            packageDir,
            pkg,
            "class Missing {} public class Owner extends Missing {"
                + " private static class String {}"
                + " public class Integer {}"
                + " public static class Long {} }",
            classNames.toArray(new String[0]));
        for (String[] imports :
            new String[][] {
              {"import static " + pkg + ".Owner.*;"},
              {
                "import static " + pkg + ".Owner.String;",
                "import static " + pkg + ".Owner.Integer;",
                "import static " + pkg + ".Owner.Long;"
              }
            }) {
          String jaif =
              convert(
                  "package q;",
                  String.join(System.lineSeparator(), imports),
                  "class C {",
                  "  void m(String x) {}",
                  "  void n(Integer x) {}",
                  "  void o(Long x) {}",
                  "}",
                  "package " + pkg + ";",
                  "public class Owner {}");
          assertMethod(jaif, "C", "m(Ljava/lang/String;)V");
          assertMethod(jaif, "C", "n(Ljava/lang/Integer;)V");
          assertMethodNamed(jaif, "C", "o");
          assertNoMethod(jaif, "C", "o(Ljava/lang/Long;)V");
        }
      } finally {
        deleteRecursively(packageDir);
      }
    }
  }

  /**
   * If the stub file omits the modifiers of a member type, then the class file of the class that
   * declares the member type determines whether a static import makes the member type available,
   * even if that class cannot be linked because its superclass is not on the classpath.
   */
  @Test
  public void testStaticImportOfOmittedModifiersFromUnlinkableStubOwner() throws Exception {
    for (boolean loadable : new boolean[] {false, true}) {
      // Use a different package each time, because the class loader retains the classes it loads.
      String pkg =
          "org.checkerframework.framework.stub.unlinkablestaticomitted"
              + (loadable ? "loadable" : "unloadable");
      Path packageDir = testClassesDirectory(pkg);
      try {
        writeClassFiles(
            packageDir,
            pkg,
            "class Missing {} public class Owner extends Missing {"
                + " private static class String {}"
                + " public class Integer {}"
                + " public static class Long {} }",
            loadable
                ? new String[] {"Owner", "Owner$String", "Owner$Integer", "Owner$Long"}
                : new String[] {"Owner"});
        for (String[] imports :
            new String[][] {
              {"import static " + pkg + ".Owner.*;"},
              {
                "import static " + pkg + ".Owner.String;",
                "import static " + pkg + ".Owner.Integer;",
                "import static " + pkg + ".Owner.Long;"
              }
            }) {
          String jaif =
              convert(
                  "package q;",
                  String.join(System.lineSeparator(), imports),
                  "class C {",
                  "  void m(String x) {}",
                  "  void n(Integer x) {}",
                  "  void o(Long x) {}",
                  "}",
                  "package " + pkg + ";",
                  "public class Owner {",
                  "  static class String {}",
                  "  class Integer {}",
                  "  class Long {}",
                  "}");
          assertMethod(jaif, "C", "m(Ljava/lang/String;)V");
          assertMethod(jaif, "C", "n(Ljava/lang/Integer;)V");
          assertMethod(jaif, "C", "o(L" + pkg.replace('.', '/') + "/Owner$Long;)V");
        }
      } finally {
        deleteRecursively(packageDir);
      }
    }
  }

  /**
   * A static import does not make available an inherited member type that is protected in another
   * package, even if the class that declares the member type cannot be linked or the member type
   * cannot be loaded.
   */
  @Test
  public void testStaticImportOfProtectedMemberTypeOfOtherPackage() throws Exception {
    for (boolean linkable : new boolean[] {false, true}) {
      // Use a different package each time, because the class loader retains the classes it loads.
      String pkg =
          "org.checkerframework.framework.stub.protectedstatic"
              + (linkable ? "linkable" : "unlinkable");
      Path packageDir = testClassesDirectory(pkg);
      try {
        writeClassFiles(
            packageDir,
            pkg,
            "class Missing {} public class Base extends Missing {"
                + " protected static class String {} }",
            linkable ? new String[] {"Missing", "Base"} : new String[] {"Base"});
        for (String imported : new String[] {"String", "*"}) {
          String jaif =
              convert(
                  "package q;",
                  "import static " + pkg + ".Sub." + imported + ";",
                  "class C {",
                  "  void m(String x) {}",
                  "}",
                  "package " + pkg + ";",
                  "public class Base {}",
                  "public class Sub extends Base {}");
          assertMethod(jaif, "C", "m(Ljava/lang/String;)V");
        }
      } finally {
        deleteRecursively(packageDir);
      }
    }
  }

  /**
   * A static import skips a member type that is not static and that the imported type inherits from
   * a class that cannot be linked, whether or not the member type can be loaded. The static import
   * makes available the static member type that another supertype declares.
   */
  @Test
  public void testStaticImportSkipsNonStaticMemberTypeOfUnlinkableSupertype() throws Exception {
    for (boolean loadable : new boolean[] {false, true}) {
      // Use a different package each time, because the class loader retains the classes it loads.
      String pkg =
          "org.checkerframework.framework.stub.unlinkablenonstatic"
              + (loadable ? "loadable" : "unloadable");
      Path packageDir = testClassesDirectory(pkg);
      try {
        writeClassFiles(
            packageDir,
            pkg,
            "class Missing {} public class Owner extends Missing { public class N {} }",
            loadable ? new String[] {"Owner", "Owner$N"} : new String[] {"Owner"});
        for (String imported : new String[] {"N", "*"}) {
          String jaif =
              convert(
                  "package q;",
                  "import static " + pkg + ".Sub." + imported + ";",
                  "class C {",
                  "  void m(N x) {}",
                  "}",
                  "package " + pkg + ";",
                  "public class Owner {}",
                  "public interface I {",
                  "  class N {}",
                  "}",
                  "public class Sub extends Owner implements I {}");
          assertMethod(jaif, "C", "m(L" + pkg.replace('.', '/') + "/I$N;)V");
        }
      } finally {
        deleteRecursively(packageDir);
      }
    }
  }

  /**
   * A supertype name whose first identifier a static import supplies denotes a member type of a
   * classpath class, not a member type of an unrelated top-level type of the stub file, {@code
   * Outer$A}, that has the same binary name. This holds whether the static import names the class
   * {@code Outer} that declares {@code A} or a class {@code Sub} that inherits {@code A}. The
   * member type {@code Unique}, which only the supertype declares, shows that the supertype name is
   * resolved.
   */
  @Test
  public void testStaticImportInSupertypeName() throws Exception {
    String pkg = "org.checkerframework.framework.stub.staticimportsupertype";
    Path packageDir = testClassesDirectory(pkg);
    try {
      writeClassFiles(
          packageDir,
          pkg,
          "public class Outer { public static class A {"
              + " public static class N { public static class Unique {} } } }"
              + " class Sub extends Outer {}",
          "Outer",
          "Outer$A",
          "Outer$A$N",
          "Outer$A$N$Unique",
          "Sub");
      for (String owner : new String[] {"Outer", "Sub"}) {
        for (String imported : new String[] {"A", "*"}) {
          String jaif =
              convert(
                  "package q;",
                  "import static " + pkg + "." + owner + "." + imported + ";",
                  "class C extends A.N {",
                  "  void m(String x) {}",
                  "  void n(Unique x) {}",
                  "}",
                  "package " + pkg + ";",
                  "public class Outer {}",
                  "public class Outer$A {",
                  "  public static class N {",
                  "    public static class String {}",
                  "  }",
                  "}");
          assertMethod(jaif, "C", "m(Ljava/lang/String;)V");
          assertMethod(jaif, "C", "n(L" + pkg.replace('.', '/') + "/Outer$A$N$Unique;)V");
        }
      }
    } finally {
      deleteRecursively(packageDir);
    }
  }

  /**
   * An unrelated top-level class whose name contains {@code $}, such as {@code Mid$Outer}, is not
   * the type {@code Mid.Outer} that a static import imports from. So the static import does not
   * make available a member type of that class, and it does not prevent an import on demand from
   * supplying the name. This holds whether or not the class can be loaded. It also holds for a
   * member type of such a class: the member type {@code Outer} of the top-level class {@code
   * Literal$Mid} is not the type {@code Literal.Mid.Outer}.
   */
  @Test
  public void testTopLevelDollarClassIsNotStaticImportOwner() throws Exception {
    String pkg = "org.checkerframework.framework.stub.dollarowner";
    Path packageDir = testClassesDirectory(pkg);
    try {
      // Omitting `Missing` makes `Mid$Unloadable` unloadable.
      writeClassFiles(
          packageDir,
          pkg,
          "class Missing {}"
              + " class Mid$Outer { public static class A {} }"
              + " class Mid$Unloadable extends Missing {}"
              + " class Literal$Mid {"
              + " public static class Outer { public static class A {} } }",
          "Mid$Outer",
          "Mid$Outer$A",
          "Mid$Unloadable",
          "Literal$Mid",
          "Literal$Mid$Outer",
          "Literal$Mid$Outer$A");
      for (String owner : new String[] {"Mid.Outer", "Mid.Unloadable", "Literal.Mid.Outer"}) {
        String jaif =
            convert(
                "package p;",
                "import static " + pkg + "." + owner + ".A;",
                "import r.*;",
                "class C {",
                "  void m(A x) {}",
                "}",
                "package r;",
                "public class A {}");
        assertMethod(jaif, "C", "m(Lr/A;)V");
      }
    } finally {
      deleteRecursively(packageDir);
    }
  }

  /**
   * A static import whose member type's class file disagrees with the class file of the imported
   * type does not stop the conversion. The class file of {@code Q$A} lists {@code Q$A$X} as its
   * member type {@code X}, but the class file of {@code Q$A$X} is that of a member type {@code A$X}
   * of {@code Q}, and the class file of {@code Q} lists no member types.
   */
  @Test
  public void testStaticImportOfIncompatibleMemberType() throws Exception {
    String pkg = "org.checkerframework.framework.stub.incompatiblestatic";
    Path packageDir = testClassesDirectory(pkg);
    try {
      writeClassFiles(packageDir, pkg, "class Q$A { public static class X {} }", "Q$A");
      // A member type whose binary name is that of `Q$A.X`, but which `Q` declares.
      writeClassFiles(packageDir, pkg, "class Q { public static class A$X {} }", "Q$A$X");
      // A class `Q` that declares no member types.
      writeClassFiles(packageDir, pkg, "class Q {}", "Q");
      String jaif =
          convert(
              "package p;",
              "import static " + pkg + ".Q$A.X;",
              "class C {",
              "  void m(X x) {}",
              "  void n(String s) {}",
              "}");
      assertMethodNamed(jaif, "C", "m");
      assertMethod(jaif, "C", "n(Ljava/lang/String;)V");
    } finally {
      deleteRecursively(packageDir);
    }
  }

  /**
   * A static import of a member type that cannot be loaded, because its superclass is not on the
   * classpath, determines the type that a name denotes, as a member type that can be loaded does.
   * So {@code String} does not denote {@code java.lang.String}.
   */
  @Test
  public void testStaticImportOfUnloadableMemberType() throws Exception {
    String pkg = "org.checkerframework.framework.stub.unloadablestatic";
    Path packageDir = testClassesDirectory(pkg);
    try {
      writeClassFiles(
          packageDir,
          pkg,
          "class Outer { public static class String extends Missing {} } class Missing {}",
          "Outer",
          "Outer$String");
      String jaif =
          convert(
              "package p;",
              "import static " + pkg + ".Outer.String;",
              "class C {",
              "  void m(String s) {}",
              "}");
      assertMethodNamed(jaif, "C", "m");
      assertNoMethod(jaif, "C", "m(Ljava/lang/String;)V");
    } finally {
      deleteRecursively(packageDir);
    }
  }

  /**
   * An inherited member type that a supertype's stub declaration supplies must be accessible where
   * the name is written. The stub file omits the access modifier of {@code
   * inheritancea.Base.Inner}, which is package-private on the classpath.
   */
  @Test
  public void testQualifiedNameOfInheritedStubMemberTypeAccessibleAtUseSite() throws Exception {
    String jaif =
        convert(
            "package q;",
            "import org.checkerframework.framework.stub.inheritancea.*;",
            "class C {",
            "  void m(BothInners.Inner x) {}",
            "}",
            "package org.checkerframework.framework.stub.inheritancea;",
            "public class Base {",
            "  static class Inner {}",
            "}",
            "class D {",
            "  void m(BothInners.Inner x) {}",
            "}");
    assertMethod(jaif, "C", "m(Lorg/checkerframework/framework/stub/inheritanceb/I$Inner;)V");
    assertMethod(jaif, "D", "m(Lorg/checkerframework/framework/stub/inheritancea/Base$Inner;)V");
  }

  /**
   * An inherited member type that a later identifier of a qualified name names must be accessible
   * where the name is written, even if the stub file declares the qualifying type. The stub file
   * declares {@code BothInners}, which inherits {@code Inner} from {@code inheritancea.Base}, where
   * it is package-private, and from {@code inheritanceb.I}.
   */
  @Test
  public void testQualifiedNameOfMemberTypeInheritedByStubTypeAccessibleAtUseSite()
      throws Exception {
    String jaif =
        convert(
            "package q;",
            "import org.checkerframework.framework.stub.inheritancea.*;",
            "class C {",
            "  void m(BothInners.Inner x) {}",
            "  void n(org.checkerframework.framework.stub.inheritancea.BothInners.Inner x) {}",
            "}",
            "package org.checkerframework.framework.stub.inheritancea;",
            "public class Base {",
            "  static class Inner {}",
            "}",
            "public class BothInners extends Base",
            "    implements org.checkerframework.framework.stub.inheritanceb.I {}",
            "class D {",
            "  void m(BothInners.Inner x) {}",
            "}");
    assertMethod(jaif, "C", "m(Lorg/checkerframework/framework/stub/inheritanceb/I$Inner;)V");
    assertMethod(jaif, "C", "n(Lorg/checkerframework/framework/stub/inheritanceb/I$Inner;)V");
    assertMethod(jaif, "D", "m(Lorg/checkerframework/framework/stub/inheritancea/Base$Inner;)V");
  }

  /**
   * After lexical lookup finds the type that the first identifier of a name names, an inherited
   * member type that a later identifier names must be accessible where the name is written. {@code
   * C} inherits {@code Prefix} from {@code inheritancea.Container}, and {@code Prefix} inherits
   * {@code Inner} from {@code inheritancea.Base}, where it is package-private, and from {@code
   * inheritanceb.I}.
   */
  @Test
  public void testMemberChainAfterLexicalLookupAccessibleAtUseSite() throws Exception {
    String jaif =
        convert(
            "package q;",
            "class C extends org.checkerframework.framework.stub.inheritancea.Container {",
            "  void m(Prefix.Inner x) {}",
            "}");
    assertMethod(jaif, "C", "m(Lorg/checkerframework/framework/stub/inheritanceb/I$Inner;)V");
  }

  /**
   * A protected inherited member type of a class in another package is accessible only in a
   * subclass of that class, so in an unrelated class, another inherited member type of the same
   * name takes precedence. Without another one, the protected one is used in a subclass.
   */
  @Test
  public void testQualifiedNameOfProtectedInheritedMemberType() throws Exception {
    String jaif =
        convert(
            "package q;",
            "import org.checkerframework.framework.stub.inheritancea.*;",
            "class C {",
            "  void m(ProtectedAndPublicInners.Inner x) {}",
            "}",
            "class E extends ProtectedSub {",
            "  void n(ProtectedSub.Inner x) {}",
            "}");
    assertMethod(jaif, "C", "m(Lorg/checkerframework/framework/stub/inheritanceb/I$Inner;)V");
    assertMethod(
        jaif, "E", "n(Lorg/checkerframework/framework/stub/inheritancea/ProtectedBase$Inner;)V");
  }

  /**
   * As in {@link #testQualifiedNameOfProtectedInheritedMemberType}, but the stub file declares the
   * qualifying type. The search of the stub declaration's supertypes continues past a protected
   * inherited member type to a public one.
   */
  @Test
  public void testQualifiedNameOfProtectedMemberTypeInheritedByStubType() throws Exception {
    String jaif =
        convert(
            "package q;",
            "import org.checkerframework.framework.stub.inheritancea.*;",
            "class C {",
            "  void m(ProtectedAndPublicInners.Inner x) {}",
            "}",
            "package org.checkerframework.framework.stub.inheritancea;",
            "public class ProtectedAndPublicInners extends ProtectedBase",
            "    implements org.checkerframework.framework.stub.inheritanceb.I {}");
    assertMethod(jaif, "C", "m(Lorg/checkerframework/framework/stub/inheritanceb/I$Inner;)V");
  }

  /**
   * As in {@link #testQualifiedNameOfProtectedInheritedMemberType} and {@link
   * #testQualifiedNameOfProtectedMemberTypeInheritedByStubType}, but the class file of the
   * protected member type {@code Base.Inner} is missing. The class file of {@code Base} records
   * that {@code Inner} is protected, so the search continues past it to the public {@code I.Inner}.
   * {@code OnlyProtected.Inner} has no other candidate, so the converter does not resolve it.
   * {@code OnlyProtected} is package-private in another package, so in package {@code q} it names
   * no type, and the converter guesses that it is in {@code q}.
   */
  @Test
  public void testUnloadableProtectedMemberTypeIsFallback() throws Exception {
    String pkg = "org.checkerframework.framework.stub.unloadableprotected";
    Path packageDir = testClassesDirectory(pkg);
    try {
      writeClassFiles(
          packageDir,
          pkg,
          "public class Both extends Base implements I {}"
              + " class OnlyProtected extends Base {}"
              + " class Base { protected static class Inner {} }"
              + " interface I { class Inner {} }",
          "Both",
          "OnlyProtected",
          "Base",
          "I",
          "I$Inner");
      String pkgPath = pkg.replace('.', '/');
      String jaif =
          convert(
              "package q;",
              "import " + pkg + ".*;",
              "class C {",
              "  void m(Both.Inner x) {}",
              "  void n(OnlyProtected.Inner x) {}",
              "}");
      assertMethod(jaif, "C", "m(L" + pkgPath + "/I$Inner;)V");
      assertNoMethod(jaif, "C", "n(L" + pkgPath + "/Base$Inner;)V");
      assertMethod(jaif, "C", "n(Lq/OnlyProtected$Inner;)V");

      jaif =
          convert(
              "package q;",
              "import " + pkg + ".*;",
              "class C {",
              "  void m(Both.Inner x) {}",
              "}",
              "package " + pkg + ";",
              "public class Both extends Base implements I {}",
              "class Base {}");
      assertMethod(jaif, "C", "m(L" + pkgPath + "/I$Inner;)V");
    } finally {
      deleteRecursively(packageDir);
    }
  }

  /**
   * A member type of a class that cannot be linked does not stop the search for an inherited member
   * type if it is not accessible where the name is written, or is protected in another package. The
   * classpath class {@code Bad} extends {@code Missing}, which is not on the classpath, and
   * declares a package-private or protected member type {@code Inner}, whose class file might be
   * missing. The stub class {@code Sub} extends {@code Bad} and implements {@code I}, which
   * declares {@code Inner}. In package {@code q}, {@code Sub.Inner} names {@code I.Inner}. In the
   * package of {@code Bad}, where {@code Bad.Inner} is accessible, the name is unresolved.
   */
  @Test
  public void testInaccessibleMemberTypeOfUnlinkableClassDoesNotStopSearch() throws Exception {
    for (boolean isProtected : new boolean[] {false, true}) {
      for (boolean innerExists : new boolean[] {false, true}) {
        // Use a different package each time, because the class loader retains the classes it loads.
        String pkg =
            "org.checkerframework.framework.stub.unlinkableaccess"
                + (isProtected ? "protected" : "package")
                + (innerExists ? "present" : "absent");
        Path packageDir = testClassesDirectory(pkg);
        try {
          writeClassFiles(
              packageDir,
              pkg,
              "class Missing {} class Bad extends Missing { "
                  + (isProtected ? "protected " : "")
                  + "static class Inner {} }",
              innerExists ? new String[] {"Bad", "Bad$Inner"} : new String[] {"Bad"});
          String jaif =
              convert(
                  "package q;",
                  "import " + pkg + ".*;",
                  "class C {",
                  "  void m(Sub.Inner x) {}",
                  "}",
                  "package " + pkg + ";",
                  "public class Sub extends Bad implements I {}",
                  "class Bad {}",
                  "public interface I {",
                  "  class Inner {}",
                  "}",
                  "class D {",
                  "  void m(Sub.Inner x) {}",
                  "}");
          assertMethod(jaif, "C", "m(L" + pkg.replace('.', '/') + "/I$Inner;)V");
          assertMethod(jaif, "D", "m(LSub/Inner;)V");
        } finally {
          deleteRecursively(packageDir);
        }
      }
    }
  }

  /**
   * If the stub file omits the access modifier of a member type, then the class file of the class
   * that declares the member type determines whether the member type is accessible, even if that
   * class cannot be linked because its superclass is not on the classpath. This holds for an import
   * on demand and for an inherited member type, whether or not the member type can be loaded.
   */
  @Test
  public void testOmittedAccessModifierOfMemberTypeOfUnlinkableClass() throws Exception {
    for (boolean loadable : new boolean[] {false, true}) {
      // Use a different package each time, because the class loader retains the classes it loads.
      String pkg =
          "org.checkerframework.framework.stub.unlinkableomittedaccess"
              + (loadable ? "loadable" : "unloadable");
      Path packageDir = testClassesDirectory(pkg);
      try {
        writeClassFiles(
            packageDir,
            pkg,
            "class Missing {} public class Outer { public static class Owner extends Missing {"
                + " private static class String {}"
                + " static class Integer {}"
                + " public static class Long {} } }",
            loadable
                ? new String[] {
                  "Outer",
                  "Outer$Owner",
                  "Outer$Owner$String",
                  "Outer$Owner$Integer",
                  "Outer$Owner$Long"
                }
                : new String[] {"Outer", "Outer$Owner"});
        String jaif =
            convert(
                "package q;",
                "import " + pkg + ".Outer.Owner.*;",
                "class C {",
                "  void m(String x) {}",
                "  void n(Integer x) {}",
                "  void o(Long x) {}",
                "}",
                "class D extends " + pkg + ".Outer.Owner {",
                "  void m(String x) {}",
                "  void n(Integer x) {}",
                "  void o(Long x) {}",
                "}",
                "package " + pkg + ";",
                "public class Outer {",
                "  public static class Owner {",
                "    static class String {}",
                "    static class Integer {}",
                "    static class Long {}",
                "  }",
                "}");
        for (String className : new String[] {"C", "D"}) {
          assertMethod(jaif, className, "m(Ljava/lang/String;)V");
          assertMethod(jaif, className, "n(Ljava/lang/Integer;)V");
          assertMethod(jaif, className, "o(L" + pkg.replace('.', '/') + "/Outer$Owner$Long;)V");
        }
      } finally {
        deleteRecursively(packageDir);
      }
    }
  }

  /**
   * The class file of an unrelated class does not determine the access modifier that the stub file
   * omits. The classpath class {@code Outer} lists a member type {@code Owner}, but the class file
   * {@code Outer$Owner}, from another compilation, is that of a top-level class, which cannot be
   * linked and declares a private member type {@code N}. So the stub member type {@code
   * Outer.Owner.N} is treated as public, and a later import on demand does not supply {@code N}.
   */
  @Test
  public void testOmittedAccessModifierAndUnrelatedUnlinkableClass() throws Exception {
    String pkg = "org.checkerframework.framework.stub.unlinkableunrelatedaccess";
    Path packageDir = testClassesDirectory(pkg);
    try {
      writeClassFiles(
          packageDir,
          pkg,
          "public class Outer { public static class Owner { static class N {} } }",
          "Outer");
      writeClassFiles(
          packageDir,
          pkg,
          "class Missing {} public class Outer$Owner extends Missing {"
              + " private static class N {} }",
          "Outer$Owner");
      String jaif =
          convert(
              "package q;",
              "import " + pkg + ".Outer.Owner.*;",
              "import r.*;",
              "class C {",
              "  void m(N x) {}",
              "}",
              "package " + pkg + ";",
              "public class Outer {",
              "  public static class Owner {",
              "    static class N {}",
              "  }",
              "}",
              "package r;",
              "public class N {}");
      assertMethod(jaif, "C", "m(L" + pkg.replace('.', '/') + "/Outer$Owner$N;)V");
    } finally {
      deleteRecursively(packageDir);
    }
  }

  /**
   * The class file of an unrelated class does not supply a member type that the stub file omits.
   * The classpath class {@code Outer} lists a member type {@code Owner}, but the class file {@code
   * Outer$Owner}, from another compilation, is that of a top-level class, which cannot be linked
   * and declares a member type {@code N}. So {@code N}, in the stub member type {@code
   * Outer.Owner}, denotes the top-level type {@code N}. As a control, the class file {@code
   * Nested$Owner} is that of the member type {@code Nested.Owner}, so it does supply {@code N}.
   */
  @Test
  public void testOmittedMemberTypeAndUnrelatedUnlinkableClass() throws Exception {
    String pkg = "org.checkerframework.framework.stub.unlinkableunrelatedmember";
    Path packageDir = testClassesDirectory(pkg);
    try {
      writeClassFiles(
          packageDir, pkg, "public class Outer { public static class Owner {} }", "Outer");
      writeClassFiles(
          packageDir,
          pkg,
          "class Missing {} public class Outer$Owner extends Missing {"
              + " public static class N {} }",
          "Outer$Owner",
          "Outer$Owner$N");
      writeClassFiles(
          packageDir,
          pkg,
          "class Missing {} public class Nested {"
              + " public static class Owner extends Missing { public static class N {} } }",
          "Nested",
          "Nested$Owner",
          "Nested$Owner$N");
      String pkgPath = pkg.replace('.', '/');
      for (String outer : new String[] {"Outer", "Nested"}) {
        String jaif =
            convert(
                "package " + pkg + ";",
                "class N {}",
                "public class " + outer + " {",
                "  public static class Owner {",
                "    void m(N x) {}",
                "  }",
                "}");
        assertMethod(
            jaif,
            outer + "$Owner",
            "m(L" + pkgPath + (outer.equals("Nested") ? "/Nested$Owner$N;)V" : "/N;)V"));
      }
    } finally {
      deleteRecursively(packageDir);
    }
  }

  /**
   * A fully qualified name whose qualifying type is on the classpath can name a member type that
   * the stub file declares in a supertype of the qualifying type, as a simple name can. So can a
   * name whose qualifying type is a classpath type of the current package.
   */
  @Test
  public void testFullyQualifiedNameOfStubMemberTypeOfClasspathSupertype() throws Exception {
    String jaif =
        convert(
            "package q;",
            "abstract class C extends java.util.AbstractMap {",
            "  void m(C.StubEntry x) {}",
            "  void n(java.util.AbstractMap.StubEntry x) {}",
            "}",
            "package java.util;",
            "public interface Map<K, V> {",
            "  class StubEntry {}",
            "}",
            "class D {",
            "  void m(AbstractMap.StubEntry x) {}",
            "}");
    assertMethod(jaif, "C", "m(Ljava/util/Map$StubEntry;)V");
    assertMethod(jaif, "C", "n(Ljava/util/Map$StubEntry;)V");
    assertMethod(jaif, "D", "m(Ljava/util/Map$StubEntry;)V");
  }

  /**
   * In a fully qualified name, the shortest prefix that names a top-level class determines the
   * class whose member types the remaining identifiers name. {@code dollar.NSub.N} names {@code
   * dollar.NBase.N}, which {@code NSub} inherits, not the unrelated top-level class {@code
   * dollar.NSub$N}.
   */
  @Test
  public void testFullyQualifiedNameOfInheritedMemberTypeAndUnrelatedClass() throws Exception {
    String jaif =
        convert(
            "package q;",
            "class C {",
            "  void m(org.checkerframework.framework.stub.dollar.NSub.N x) {}",
            "}");
    assertMethod(jaif, "C", "m(Lorg/checkerframework/framework/stub/dollar/NBase$N;)V");
  }

  /**
   * A name whose qualifying type is a classpath type of the current package does not resolve to an
   * unrelated stub declaration whose binary name is the one that a member type would have. The
   * classpath class {@code dollar.NSub} has no member type {@code Missing}, and the stub file
   * declares an unrelated top-level class {@code dollar.NSub$Missing}. So an import on demand
   * supplies {@code NSub.Missing}.
   */
  @Test
  public void testCurrentPackageQualifierAndUnrelatedStubDeclaration() throws Exception {
    String jaif =
        convert(
            "package org.checkerframework.framework.stub.dollar;",
            "import r.*;",
            "class C {",
            "  void m(NSub.Missing x) {}",
            "}",
            "class NSub$Missing {}",
            "package r;",
            "public class NSub {",
            "  public static class Missing {}",
            "}");
    assertNoMethod(jaif, "C", "m(Lorg/checkerframework/framework/stub/dollar/NSub$Missing;)V");
    assertMethod(jaif, "C", "m(Lr/NSub$Missing;)V");
  }

  /**
   * A classpath member type whose binary name, without its package, is the first identifier of a
   * name is not a type of the current package, so the name does not denote one of its member types.
   * The classpath class {@code Outer.Inner} inherits a member type {@code N} from {@code Base}, but
   * {@code Outer$Inner.N} names the member type {@code N} of the top-level stub class {@code
   * r.Outer$Inner}, which an import on demand makes available.
   */
  @Test
  public void testCurrentPackageQualifierIsNotMemberType() throws Exception {
    String pkg = "org.checkerframework.framework.stub.nestedqualifier";
    Path packageDir = testClassesDirectory(pkg);
    try {
      writeClassFiles(
          packageDir,
          pkg,
          "class Base { public static class N {} }"
              + " class Outer { public static class Inner extends Base {} }",
          "Base",
          "Base$N",
          "Outer",
          "Outer$Inner");
      String jaif =
          convert(
              "package " + pkg + ";",
              "import r.*;",
              "class C {",
              "  void m(Outer$Inner.N x) {}",
              "}",
              "package r;",
              "public class Outer$Inner {",
              "  public static class N {}",
              "}");
      assertNoMethod(jaif, "C", "m(Lorg/checkerframework/framework/stub/nestedqualifier/Base$N;)V");
      assertMethod(jaif, "C", "m(Lr/Outer$Inner$N;)V");
    } finally {
      deleteRecursively(packageDir);
    }
  }

  /**
   * In a fully qualified name, a prefix that names a member type, rather than a top-level class,
   * does not determine the class whose member types the remaining identifiers name. The classpath
   * has a member type {@code Outer.Inner}, whose binary name is {@code p.Outer$Inner}, and a
   * top-level class {@code Target} in the package {@code p.Outer$Inner}. The name {@code
   * p.Outer$Inner.Target} names that top-level class.
   */
  @Test
  public void testFullyQualifiedNameWithMemberTypePrefix() throws Exception {
    String pkg = "org.checkerframework.framework.stub.nestedprefix";
    Path packageDir = testClassesDirectory(pkg);
    try {
      // A top-level class in a package whose name is the binary name of `Outer.Inner`.
      // Compile `Target` first:  javac rejects a package whose name is that of a class on the
      // classpath.
      writeClassFiles(
          packageDir.resolve("Outer$Inner"),
          pkg + ".Outer$Inner",
          "public class Target {}",
          "Target");
      writeClassFiles(
          packageDir,
          pkg,
          "public class Outer { public static class Inner {} }",
          "Outer",
          "Outer$Inner");
      String jaif =
          convert(
              "package q;",
              "import " + pkg + ".Outer$Inner.Target;",
              "class C {",
              "  void m(Target x) {}",
              "}");
      assertMethod(
          jaif, "C", "m(Lorg/checkerframework/framework/stub/nestedprefix/Outer$Inner/Target;)V");
    } finally {
      deleteRecursively(packageDir);
    }
  }

  /**
   * A class whose declaring class cannot be loaded is not a top-level class, and the conversion
   * does not fail. The class file of {@code Host} has a version that is too new for any JVM, but
   * its member type {@code Host.N} can be loaded.
   */
  @Test
  public void testFullyQualifiedNameWithUnloadableDeclaringClass() throws Exception {
    String pkg = "org.checkerframework.framework.stub.unloadablehost";
    Path packageDir = testClassesDirectory(pkg);
    try {
      // A top-level class in the package `Host$N`, which a prefix that wrongly named a top-level
      // class `Host$N` would hide.
      String targetPkg = pkg + ".Host$N";
      // Compile `Target` first:  javac rejects a package whose name is that of a class on the
      // classpath.
      writeClassFiles(
          testClassesDirectory(targetPkg), targetPkg, "public class Target {}", "Target");
      writeClassFiles(packageDir, pkg, "class Host { static class N {} }", "Host", "Host$N");
      // Set the major version of the class file of `Host` to 0xFFFF.
      Path hostClassFile = packageDir.resolve("Host.class");
      byte[] bytes = Files.readAllBytes(hostClassFile);
      bytes[6] = (byte) 0xFF;
      bytes[7] = (byte) 0xFF;
      Files.write(hostClassFile, bytes);
      String jaif =
          convert(
              "package q;",
              "import " + targetPkg + ".Target;",
              "class C {",
              "  void m(" + pkg + ".Host$N x) {}",
              "  void n(Target x) {}",
              "  void o(" + pkg + ".Host.N x) {}",
              "  void p(" + pkg + ".Host.Other x) {}",
              "}");
      String pkgPath = pkg.replace('.', '/');
      assertMethod(jaif, "C", "m(L" + pkgPath + "/Host$N;)V");
      assertMethod(jaif, "C", "n(L" + targetPkg.replace('.', '/') + "/Target;)V");
      // The class file of `Host` lists its member type `N`, which can be loaded.
      assertMethod(jaif, "C", "o(L" + pkgPath + "/Host$N;)V");
      // `Host` might inherit a member type `Other`, so the name is unresolved.
      assertMethod(jaif, "C", "p(L" + pkgPath + "/Host/Other;)V");
    } finally {
      deleteRecursively(packageDir);
    }
  }

  /**
   * A name can denote a member type of a member type that cannot be loaded. The member type {@code
   * Outer.Inner} cannot be loaded, because its superclass {@code Missing} is not on the classpath,
   * but its member type {@code Deep} can be. The class file of {@code Outer} shows that {@code
   * Outer} declares {@code Inner}.
   */
  @Test
  public void testMemberTypeOfUnloadableMemberTypeFromOtherPackage() throws Exception {
    String pkg = "org.checkerframework.framework.stub.unloadableinner";
    Path packageDir = testClassesDirectory(pkg);
    try {
      writeClassFiles(
          packageDir,
          pkg,
          "class Missing {}"
              + " class Outer { public static class Inner extends Missing {"
              + " public static class Deep {} } }",
          "Outer",
          "Outer$Inner",
          "Outer$Inner$Deep");
      String pkgPath = pkg.replace('.', '/');
      String jaif =
          convert(
              "package q;",
              "class C {",
              "  void m(" + pkg + ".Outer.Inner.Deep x) {}",
              "  void n(" + pkg + ".Outer.Inner x) {}",
              "}",
              "package " + pkg + ";",
              "class D {",
              "  void m(Outer.Inner.Deep x) {}",
              "}");
      assertMethod(jaif, "C", "m(L" + pkgPath + "/Outer$Inner$Deep;)V");
      assertMethod(jaif, "C", "n(L" + pkgPath + "/Outer$Inner;)V");
      assertMethod(jaif, "D", "m(L" + pkgPath + "/Outer$Inner$Deep;)V");
    } finally {
      deleteRecursively(packageDir);
    }
  }

  /**
   * A member type that a classpath type declares is inherited even if the stub file declares the
   * type and omits the member type. Its simple name denotes it too.
   */
  @Test
  public void testInheritedClasspathMemberTypeOmittedByStub() throws Exception {
    String jaif =
        convert(
            "package q;",
            "abstract class C extends java.util.AbstractMap {",
            "  void m(C.SimpleEntry x) {}",
            "  void n(SimpleEntry x) {}",
            "  void o(C.Entry x) {}",
            "}",
            "package java.util;",
            "public abstract class AbstractMap<K, V> implements Map<K, V> {}");
    assertMethod(jaif, "C", "m(Ljava/util/AbstractMap$SimpleEntry;)V");
    assertMethod(jaif, "C", "n(Ljava/util/AbstractMap$SimpleEntry;)V");
    assertMethod(jaif, "C", "o(Ljava/util/Map$Entry;)V");
  }

  /**
   * A member type that a classpath type declares, and that the stub file's declaration of the type
   * omits, hides the member types of the same name that the type inherits.
   */
  @Test
  public void testClasspathMemberTypeOmittedByStubHidesInherited() throws Exception {
    String jaif =
        convert(
            "package java.util;",
            "public class TreeMap<K, V> implements Map<K, V> {",
            "  void m(Entry x) {}",
            "  void n(TreeMap.Entry x) {}",
            "}");
    assertMethod(jaif, "TreeMap", "m(Ljava/util/TreeMap$Entry;)V");
    assertMethod(jaif, "TreeMap", "n(Ljava/util/TreeMap$Entry;)V");
  }

  /**
   * A member type that a classpath type inherits is inherited even if the stub file declares the
   * type and omits the supertype from which the classpath type inherits it.
   */
  @Test
  public void testInheritedClasspathMemberTypeOfSupertypeOmittedByStub() throws Exception {
    String jaif =
        convert(
            "package q;",
            "abstract class C extends java.util.AbstractMap {",
            "  void m(C.SimpleEntry x) {}",
            "  void n(Entry x) {}",
            "  void o(C.Entry x) {}",
            "}",
            "package java.util;",
            "public abstract class AbstractMap<K, V> {}");
    assertMethod(jaif, "C", "m(Ljava/util/AbstractMap$SimpleEntry;)V");
    assertMethod(jaif, "C", "n(Ljava/util/Map$Entry;)V");
    assertMethod(jaif, "C", "o(Ljava/util/Map$Entry;)V");
  }

  /**
   * An import on demand of a type makes available a member type that the type's classpath
   * counterpart declares, even if the stub file's declaration of the type omits it.
   */
  @Test
  public void testOnDemandImportOfClasspathMemberTypeOmittedByStub() throws Exception {
    String jaif =
        convert(
            "package java.util;",
            "import java.util.TreeMap.*;",
            "abstract class C {",
            "  void m(Entry x) {}",
            "}",
            "package java.util;",
            "public class TreeMap<K, V> implements Map<K, V> {}");
    assertMethod(jaif, "C", "m(Ljava/util/TreeMap$Entry;)V");
  }

  /**
   * The name of the owner of an import on demand can denote a member type that the classpath
   * declares and that the stub file omits. Such a member type hides one of the same name that the
   * stub declaration of its enclosing type inherits, so the import does not make available the
   * member types of the inherited one.
   */
  @Test
  public void testOnDemandImportOwnerOmittedByStubHidesInherited() throws Exception {
    String jaif =
        convert(
            "package q;",
            "import java.util.AbstractMap.SimpleEntry.*;",
            "import r.*;",
            "class C {",
            "  void m(X x) {}",
            "}",
            "package r;",
            "public class X {}",
            "package java.util;",
            "public abstract class AbstractMap<K, V> implements I {}",
            "public interface I {",
            "  class SimpleEntry {",
            "    public static class X {}",
            "  }",
            "}");
    assertMethod(jaif, "C", "m(Lr/X;)V");
  }

  /**
   * A partial stub declaration of a type on the classpath can omit a supertype. Via an import on
   * demand, a member type that the type inherits on the classpath takes precedence over a name that
   * the converter would guess from the stub declaration. A name of a member type that neither the
   * stub file nor the classpath declares is still guessed from the stub declaration.
   */
  @Test
  public void testOnDemandImportOfPartialStubType() throws Exception {
    String jaif =
        convert(
            "package q;",
            "import java.util.*;",
            "import p.*;",
            "class C {",
            "  void m(AbstractMap.Entry e) {}",
            "  void n(B.Missing x) {}",
            "}",
            "package java.util;",
            "public abstract class AbstractMap {}",
            "package p;",
            "public class B {}");
    assertMethod(jaif, "C", "m(Ljava/util/Map$Entry;)V");
    assertMethod(jaif, "C", "n(Lp/B$Missing;)V");

    // The stub declaration names a supertype that cannot be resolved.  Its simple name is not that
    // of `Map`, so the converter still searches `Map`, a supertype of the classpath type.  The
    // stub file's declaration of `Map` declares a member type `Extra` that the classpath `Map`
    // does not, so finding it shows that the converter searched the stub hierarchy, rather than
    // falling back to the classpath.
    jaif =
        convert(
            "package q;",
            "import java.util.*;",
            "class C {",
            "  void m(AbstractMap.Entry e) {}",
            "  void n(AbstractMap.Extra e) {}",
            "}",
            "package java.util;",
            "public abstract class AbstractMap implements Unresolved {}",
            "public interface Map<K, V> {",
            "  class Extra {}",
            "}");
    assertMethod(jaif, "C", "m(Ljava/util/Map$Entry;)V");
    assertMethod(jaif, "C", "n(Ljava/util/Map$Extra;)V");

    // The stub declaration names a supertype that cannot be resolved and whose simple name is that
    // of `Map`, but its qualifier is not the package of `Map`, which is top-level, so it cannot
    // denote `Map`.  The converter searches `Map`, both via the classpath type that the import on
    // demand makes available and via the fully qualified name, so the name has the same binary
    // name whether it is written via the import or fully qualified.
    jaif =
        convert(
            "package q;",
            "import java.util.*;",
            "class C {",
            "  void m(AbstractMap.Entry e) {}",
            "  void n(java.util.AbstractMap.Entry e) {}",
            "}",
            "package java.util;",
            "public abstract class AbstractMap implements missing.Map {}");
    assertMethod(jaif, "C", "m(Ljava/util/Map$Entry;)V");
    assertMethod(jaif, "C", "n(Ljava/util/Map$Entry;)V");
  }

  /**
   * A supertype that a stub declaration names but that cannot be resolved does not prevent a search
   * of an unrelated supertype of the classpath type. It does prevent a search of a classpath
   * supertype that it might denote. A qualified name such as {@code missing.Map} cannot denote the
   * top-level {@code java.util.Map}, whose package is not {@code missing}.
   */
  @Test
  public void testUnresolvedSupertypeDoesNotHideUnrelatedClasspathSupertype() throws Exception {
    String jaif =
        convert(
            "package q;",
            "abstract class C extends java.util.AbstractMap {",
            "  void m(C.Entry x) {}",
            "}",
            "package java.util;",
            "public abstract class AbstractMap<K, V> implements missing.Marker {}");
    assertMethod(jaif, "C", "m(Ljava/util/Map$Entry;)V");

    jaif =
        convert(
            "package q;",
            "abstract class C extends java.util.AbstractMap {",
            "  void m(C.Entry x) {}",
            "}",
            "package java.util;",
            "public abstract class AbstractMap<K, V> implements missing.Map {}");
    assertMethod(jaif, "C", "m(Ljava/util/Map$Entry;)V");
  }

  /**
   * A qualified name of a supertype that a stub declaration names but that cannot be resolved might
   * denote a classpath supertype that is a member type, via a type that inherits it, so the
   * converter does not search that classpath supertype. The classpath class {@code Base} implements
   * the member type {@code Holder.Edge}, which declares {@code N}. The stub declaration of {@code
   * Base} names the unresolvable {@code missing.Edge}, which might denote {@code Holder.Edge}, so
   * the converter does not resolve {@code Base.N} to {@code Holder.Edge.N}. As a control, the stub
   * declaration names {@code missing.Other}, whose simple name differs, and the converter does
   * resolve {@code Base.N} to {@code Holder.Edge.N}.
   */
  @Test
  public void testUnresolvedQualifiedSupertypeMayDenoteClasspathMemberType() throws Exception {
    String pkg = "org.checkerframework.framework.stub.unresolvedqualifiedsuper";
    Path packageDir = testClassesDirectory(pkg);
    try {
      writeClassFiles(
          packageDir,
          pkg,
          "class Holder { public interface Edge { class N {} } }"
              + " class Base implements Holder.Edge {}",
          "Holder",
          "Holder$Edge",
          "Holder$Edge$N",
          "Base");
      String pkgPath = pkg.replace('.', '/');
      String jaif =
          convert(
              "package " + pkg + ";",
              "class Base implements missing.Edge {}",
              "class C {",
              "  void m(Base.N x) {}",
              "}");
      assertNoMethod(jaif, "C", "m(L" + pkgPath + "/Holder$Edge$N;)V");
      assertMethod(jaif, "C", "m(L" + pkgPath + "/Base$N;)V");

      jaif =
          convert(
              "package " + pkg + ";",
              "class Base implements missing.Other {}",
              "class C {",
              "  void m(Base.N x) {}",
              "}");
      assertMethod(jaif, "C", "m(L" + pkgPath + "/Holder$Edge$N;)V");
    } finally {
      deleteRecursively(packageDir);
    }
  }

  /**
   * A member type that the classpath counterpart of a stub type declares hides a member type of the
   * same name that a supertype named in the stub declaration declares.
   */
  @Test
  public void testClasspathDeclaredMemberTypeHidesStubSupertypeMemberType() throws Exception {
    String jaif =
        convert(
            "package q;",
            "public interface I {",
            "  class SimpleEntry {}",
            "}",
            "class Use {",
            "  void m(java.util.AbstractMap.SimpleEntry x) {}",
            "}",
            "package java.util;",
            "public abstract class AbstractMap<K, V> implements q.I {",
            "  void m(SimpleEntry x) {}",
            "}");
    assertMethod(jaif, "Use", "m(Ljava/util/AbstractMap$SimpleEntry;)V");
    assertMethod(jaif, "AbstractMap", "m(Ljava/util/AbstractMap$SimpleEntry;)V");
  }

  /**
   * A search of the supertypes of a classpath type uses the stub declaration of each supertype that
   * the stub file declares. {@code java.util.AbstractMap} has no stub declaration, but its
   * supertype {@code java.util.Map} does.
   */
  @Test
  public void testStubMemberTypeOfClasspathSupertype() throws Exception {
    String jaif =
        convert(
            "package q;",
            "abstract class C extends java.util.AbstractMap {",
            "  void m(C.StubEntry x) {}",
            "  void n(C.Entry x) {}",
            "}",
            "package java.util;",
            "public interface Map<K, V> {",
            "  class StubEntry {}",
            "}");
    assertMethod(jaif, "C", "m(Ljava/util/Map$StubEntry;)V");
    assertMethod(jaif, "C", "n(Ljava/util/Map$Entry;)V");
  }

  /**
   * A name that an import on demand makes available can name a member type that the stub file
   * declares in a supertype of a classpath type, even though no class on the classpath has the
   * member type's binary name.
   */
  @Test
  public void testOnDemandImportOfStubMemberTypeOfClasspathSupertype() throws Exception {
    String jaif =
        convert(
            "package q;",
            "import java.util.*;",
            "class C {",
            "  void m(AbstractMap.StubEntry x) {}",
            "}",
            "package java.util;",
            "public interface Map<K, V> {",
            "  class StubEntry {}",
            "}");
    assertMethod(jaif, "C", "m(Ljava/util/Map$StubEntry;)V");
  }

  /**
   * A converter that the public constructor creates finds the stub declaration of a supertype of a
   * classpath type in the compilation unit that it visits.
   */
  @Test
  public void testStubMemberTypeOfClasspathSupertypeInVisitedCompilationUnit() {
    AScene scene = new AScene();
    ToIndexFileConverter cuConverter =
        new ToIndexFileConverter(null, Collections.emptyList(), scene, Collections.emptyMap());
    CompilationUnit cu =
        StaticJavaParser.parse(
            String.join(
                System.lineSeparator(),
                "package java.util;",
                "abstract class C extends AbstractMap {",
                "  void m(StubEntry x) {}",
                "}",
                "interface Map<K, V> {",
                "  class StubEntry {}",
                "}"));
    cu.getType(0).accept(cuConverter, scene.classes.getVivify("java.util.C"));
    Assert.assertNotNull(
        scene.classes.get("java.util.C").methods.get("m(Ljava/util/Map$StubEntry;)V"));
  }

  /**
   * A stub declaration that has the binary name of a supertype of a classpath type, but that is
   * declared differently, does not replace the supertype in a search of the classpath type's
   * supertypes. {@code dollar.InnerSub} extends the top-level class {@code dollar.Outer$Inner},
   * whose member type {@code Deep} is package-private, rather than a member type {@code Inner} of a
   * class {@code dollar.Outer}.
   */
  @Test
  public void testStubDeclarationDeclaredDifferentlyThanClasspathSupertype() throws Exception {
    String jaif =
        convert(
            "package org.checkerframework.framework.stub.dollar;",
            "class C extends InnerSub {",
            "  void m(Deep x) {}",
            "}",
            "class Outer {",
            "  static class Inner {",
            "    private static class Deep {}",
            "  }",
            "}");
    assertMethod(jaif, "C", "m(Lorg/checkerframework/framework/stub/dollar/Outer$Inner$Deep;)V");
  }

  /**
   * An import on demand of a type does not make available a member type whose stub declaration is
   * inaccessible, even if the classpath class with the same binary name is accessible. So a later
   * import on demand supplies the name.
   */
  @Test
  public void testOnDemandImportOfInaccessibleStubMemberTypeThatIsAccessibleOnClasspath()
      throws Exception {
    String jaif =
        convert(
            "package q;",
            "import java.util.AbstractMap.*;",
            "import r.*;",
            "class C {",
            "  void m(SimpleEntry x) {}",
            "}",
            "package java.util;",
            "public abstract class AbstractMap<K, V> {",
            "  private static class SimpleEntry {}",
            "}",
            "package r;",
            "public class SimpleEntry {}");
    assertMethod(jaif, "C", "m(Lr/SimpleEntry;)V");
  }

  /**
   * A search for a member type does not skip the classpath counterpart of a stub type whose member
   * type cannot be loaded. The stub declares {@code A}, which implements the classpath interface
   * {@code I}, and omits the member type {@code X} that the classpath class {@code A} declares. The
   * converter cannot load {@code A$X}, because the superclass of {@code A.X} is not on the
   * classpath. It must not resolve {@code X}, written in the body of {@code A} or of its stub
   * subclass {@code C}, to {@code I.X}. The class file of {@code A} lists {@code X} as a member
   * type, so {@code X}, written in the body of {@code A}, denotes {@code A.X}, as in {@link
   * #testUnloadableClasspathMemberTypeShadowsTopLevelType}. Whether {@code C} inherits {@code A.X}
   * cannot be determined, so {@code X}, written in the body of {@code C}, is unresolved.
   */
  @Test
  public void testClasspathDeclaredMemberTypeSearchStopsAtUnreadableCounterpart() throws Exception {
    String pkg = "org.checkerframework.framework.stub.unreadablecounterpart";
    Path packageDir = testClassesDirectory(pkg);
    try {
      writeClassFiles(
          packageDir,
          pkg,
          "class Missing {}"
              + " class A implements I { public static class X extends Missing {} }"
              + " interface I { class X {} }",
          "A",
          "A$X",
          "I",
          "I$X");
      String jaif =
          convert(
              "package " + pkg + ";",
              "import " + pkg + ".*;",
              "class A implements I {",
              "  void m(X x) {}",
              "}",
              "class C extends A {",
              "  void m(X x) {}",
              "}");
      String pkgPath = pkg.replace('.', '/');
      for (String className : new String[] {"A", "C"}) {
        assertNoMethod(jaif, className, "m(L" + pkgPath + "/I$X;)V");
      }
      assertMethod(jaif, "A", "m(L" + pkgPath + "/A$X;)V");
      assertMethod(jaif, "C", "m(LX;)V");
    } finally {
      deleteRecursively(packageDir);
    }
  }

  /**
   * The converter resolves a name to a member type that the classpath counterpart of a stub type
   * declares even if the class file of another member type of the counterpart is too new for this
   * JVM, so that reading the counterpart's member types throws an {@link
   * UnsupportedClassVersionError}. The converter loads {@code B$X} by its binary name instead.
   */
  @Test
  public void testClasspathDeclaredMemberTypeWithTooNewSibling() throws Exception {
    String pkg = "org.checkerframework.framework.stub.toonewcounterpartsibling";
    Path packageDir = testClassesDirectory(pkg);
    try {
      writeClassFiles(
          packageDir,
          pkg,
          "class B { public static class X {} public static class N {} }",
          "B",
          "B$X",
          "B$N");
      makeClassFileVersionUnsupported(packageDir.resolve("B$N.class"));
      String jaif =
          convert(
              "package " + pkg + ";", //
              "class B {",
              "  void m(X x) {}",
              "}");
      assertMethod(jaif, "B", "m(L" + pkg.replace('.', '/') + "/B$X;)V");
    } finally {
      deleteRecursively(packageDir);
    }
  }

  /**
   * A classpath class that has a member type that cannot be linked does not prevent the converter
   * from resolving a name that the class does not declare. The superclass of the member type {@code
   * N} of {@code B} and of {@code S} is not on the classpath. The stub file declares {@code B}, and
   * declares {@code D}, which extends the classpath class {@code S}. Neither {@code B} nor {@code
   * S} declares a member type {@code String}, so {@code String} is {@code java.lang.String}. As a
   * control, the classpath class {@code E} declares a member type {@code String} whose class file
   * is missing, so {@code String}, written in the body of {@code E}, is {@code E.String}: a missing
   * class file does not show that a class declares no such member type.
   */
  @Test
  public void testUnlinkableMemberTypeDoesNotAffectUndeclaredName() throws Exception {
    String pkg = "org.checkerframework.framework.stub.undeclaredname";
    Path packageDir = testClassesDirectory(pkg);
    try {
      writeClassFiles(
          packageDir,
          pkg,
          "class Missing {}"
              + " class B { public static class N extends Missing {} }"
              + " class S { public static class N extends Missing {} }"
              + " class E { public static class N extends Missing {}"
              + " public static class String {} }",
          "B",
          "B$N",
          "S",
          "S$N",
          "E",
          "E$N");
      String jaif =
          convert(
              "package " + pkg + ";",
              "class B {",
              "  void m(String x) {}",
              "}",
              "class D extends S {",
              "  void m(String x) {}",
              "}",
              "class E {",
              "  void m(String x) {}",
              "}");
      assertMethod(jaif, "B", "m(Ljava/lang/String;)V");
      assertMethod(jaif, "D", "m(Ljava/lang/String;)V");
      assertMethod(jaif, "E", "m(L" + pkg.replace('.', '/') + "/E$String;)V");
    } finally {
      deleteRecursively(packageDir);
    }
  }

  /**
   * A member type of the classpath counterpart of a stub type that cannot be loaded does not
   * prevent the converter from finding that the counterpart declares no member type of another
   * name. The classpath class {@code C} declares only {@code N}, whose superclass is not on the
   * classpath, so the converter cannot load the member types of {@code C}. The class file of {@code
   * C} lists no member type {@code String}, though, so the converter resolves {@code String},
   * written in the body of the stub class {@code C} or of its stub subclass {@code D}, to {@code
   * java.lang.String}.
   */
  @Test
  public void testClasspathCounterpartWithUnloadableUnrelatedMemberType() throws Exception {
    String pkg = "org.checkerframework.framework.stub.unloadableunrelatedcounterpart";
    Path packageDir = testClassesDirectory(pkg);
    try {
      writeClassFiles(
          packageDir,
          pkg,
          "class Missing {} class C { public static class N extends Missing {} }",
          "C",
          "C$N");
      String jaif =
          convert(
              "package " + pkg + ";",
              "class C {",
              "  void m(String x) {}",
              "}",
              "class D extends C {",
              "  void m(String x) {}",
              "}");
      for (String className : new String[] {"C", "D"}) {
        assertMethod(jaif, className, "m(Ljava/lang/String;)V");
      }
    } finally {
      deleteRecursively(packageDir);
    }
  }

  /**
   * A member type of a classpath class that cannot be loaded does not prevent a search for an
   * inherited member type of another name from continuing with other supertypes. The classpath
   * class {@code D} extends {@code A} and implements {@code I}. {@code A} declares only {@code N},
   * whose superclass is not on the classpath, so the converter cannot load the member types of
   * {@code A}. The class file of {@code A} lists no member type {@code X}, though, so the converter
   * resolves {@code X}, written in the body of the stub subclass {@code C} of {@code D}, to {@code
   * I.X}.
   */
  @Test
  public void testInheritedMemberTypeSearchPassesUnloadableUnrelatedMemberType() throws Exception {
    String pkg = "org.checkerframework.framework.stub.unloadableunrelatedmember";
    Path packageDir = testClassesDirectory(pkg);
    try {
      writeClassFiles(
          packageDir,
          pkg,
          "class Missing {}"
              + " class A { public static class N extends Missing {} }"
              + " interface I { class X {} }"
              + " class D extends A implements I {}",
          "A",
          "A$N",
          "I",
          "I$X",
          "D");
      String jaif =
          convert(
              "package " + pkg + ";",
              "import " + pkg + ".*;",
              "class C extends D {",
              "  void m(X x) {}",
              "}");
      assertMethod(jaif, "C", "m(L" + pkg.replace('.', '/') + "/I$X;)V");
    } finally {
      deleteRecursively(packageDir);
    }
  }

  /**
   * A search for a member type does not skip the classpath counterpart of a stub member type whose
   * declaring class cannot be read. The stub declares {@code Outer.Inner}, which implements the
   * classpath interface {@code I}, and omits the member type {@code X} that the classpath class
   * {@code Outer.Inner} declares. The class file of {@code Outer} is too new for this JVM, so the
   * converter cannot tell whether the class {@code Outer$Inner} is the counterpart of {@code
   * Outer.Inner}, nor whether that counterpart declares {@code X}. It must not resolve {@code X},
   * written in the body of {@code Inner}, to {@code I.X}.
   */
  @Test
  public void testClasspathDeclaredMemberTypeSearchStopsAtUnreadableDeclaringClass()
      throws Exception {
    String pkg = "org.checkerframework.framework.stub.unreadabledeclaringclass";
    Path packageDir = testClassesDirectory(pkg);
    try {
      writeClassFiles(
          packageDir,
          pkg,
          "class Outer { static class Inner implements I { static class X {} } }"
              + " interface I { class X {} }",
          "Outer",
          "Outer$Inner",
          "Outer$Inner$X",
          "I",
          "I$X");
      makeClassFileVersionUnsupported(packageDir.resolve("Outer.class"));
      String jaif =
          convert(
              "package " + pkg + ";",
              "import " + pkg + ".*;",
              "class Outer {",
              "  static class Inner implements I {",
              "    void m(X x) {}",
              "  }",
              "}");
      assertNoMethod(jaif, "Outer$Inner", "m(L" + pkg.replace('.', '/') + "/I$X;)V");
      assertMethod(jaif, "Outer$Inner", "m(LX;)V");
    } finally {
      deleteRecursively(packageDir);
    }
  }

  /**
   * A search for a member type does not skip the classpath counterpart of a stub type that cannot
   * be linked. The stub declares {@code A}, which implements the classpath interface {@code I}, and
   * omits the member type {@code X} that the classpath class {@code A} declares. The superclass of
   * the classpath class {@code A} is not on the classpath, so the converter cannot load {@code A}.
   * The class file of {@code A} lists {@code X}, though, so the converter must resolve {@code X},
   * written in the body of {@code A}, to {@code A.X} rather than to {@code I.X}.
   */
  @Test
  public void testClasspathDeclaredMemberTypeSearchStopsAtUnlinkableCounterpart() throws Exception {
    String pkg = "org.checkerframework.framework.stub.unlinkablecounterpartsearch";
    Path packageDir = testClassesDirectory(pkg);
    try {
      writeClassFiles(
          packageDir,
          pkg,
          "class Missing {}"
              + " class A extends Missing implements I { public static class X {} }"
              + " interface I { class X {} }",
          "A",
          "A$X",
          "I",
          "I$X");
      String jaif =
          convert(
              "package " + pkg + ";",
              "import " + pkg + ".*;",
              "class A implements I {",
              "  void m(X x) {}",
              "}");
      assertNoMethod(jaif, "A", "m(L" + pkg.replace('.', '/') + "/I$X;)V");
      assertMethod(jaif, "A", "m(L" + pkg.replace('.', '/') + "/A$X;)V");
    } finally {
      deleteRecursively(packageDir);
    }
  }

  /**
   * A stub declaration of a type whose class file is too new for this JVM does not make a search
   * for an inherited member type skip the type: the class file might declare a member type that the
   * stub file omits. The stub class {@code Outer.C} extends the stub class {@code Bad}, whose class
   * file is too new, so the converter must not resolve {@code Target}, written in the body of
   * {@code C}, to {@code Outer.Target}. As a control, {@code Outer.D} extends the stub class {@code
   * Good}, whose class file is readable and declares no {@code Target}, so the converter does
   * resolve {@code Target}, written in the body of {@code D}, to {@code Outer.Target}.
   */
  @Test
  public void testInheritedMemberTypeSearchStopsAtTooNewStubSuperclass() throws Exception {
    String pkg = "org.checkerframework.framework.stub.toonewstubsuperclass";
    Path packageDir = testClassesDirectory(pkg);
    try {
      writeClassFiles(
          packageDir, pkg, "class Good {} class Bad { class Target {} }", "Good", "Bad");
      makeClassFileVersionUnsupported(packageDir.resolve("Bad.class"));
      String jaif =
          convert(
              "package " + pkg + ";",
              "class Good {}",
              "class Bad {}",
              "class Outer {",
              "  class Target {}",
              "  class C extends Bad {",
              "    void m(Target x) {}",
              "  }",
              "  class D extends Good {",
              "    void m(Target x) {}",
              "  }",
              "}");
      String outerTarget = "m(L" + pkg.replace('.', '/') + "/Outer$Target;)V";
      assertNoMethod(jaif, "Outer$C", outerTarget);
      // The converter emits `Outer.C.m`, with the unresolved name.
      assertMethod(jaif, "Outer$C", "m(LTarget;)V");
      assertMethod(jaif, "Outer$D", outerTarget);
    } finally {
      deleteRecursively(packageDir);
    }
  }

  /**
   * A stub declaration of a type whose class on the classpath is its own superclass does not make a
   * search for an inherited member type skip the type: the class file might declare a member type
   * that the stub file omits. The classpath class {@code Bad} extends {@code Y}, which extends
   * {@code Bad}. The stub class {@code Outer.C} extends the stub class {@code Bad}, so the
   * converter must not resolve {@code Target}, written in the body of {@code C}, to {@code
   * Outer.Target}.
   */
  @Test
  public void testInheritedMemberTypeSearchStopsAtCircularStubSuperclass() throws Exception {
    String pkg = "org.checkerframework.framework.stub.circularstubsuperclass";
    Path packageDir = testClassesDirectory(pkg);
    try {
      writeClassFiles(packageDir, pkg, "class Bad extends Y {} class Y {}", "Bad");
      writeClassFiles(packageDir, pkg, "class Bad {} class Y extends Bad {}", "Y");
      String jaif =
          convert(
              "package " + pkg + ";",
              "class Bad {}",
              "class Outer {",
              "  class Target {}",
              "  class C extends Bad {",
              "    void m(Target x) {}",
              "  }",
              "}");
      assertNoMethod(jaif, "Outer$C", "m(L" + pkg.replace('.', '/') + "/Outer$Target;)V");
      // The converter emits `Outer.C.m`, with the unresolved name.
      assertMethod(jaif, "Outer$C", "m(LTarget;)V");
    } finally {
      deleteRecursively(packageDir);
    }
  }

  /**
   * A fully qualified supertype name denotes the classpath class whose owner chain it spells, not a
   * stub type that merely has the same binary name. The fully qualified name {@code A.B.N} denotes
   * the classpath member type {@code N} of the member type {@code B} of {@code A}, which inherits
   * {@code X} from the classpath interface {@code I}. The stub file declares a top-level class
   * {@code A$B} whose member type {@code N}, which has the same binary name, declares its own
   * {@code X}. The converter resolves {@code X}, written in the body of the stub class {@code C}
   * that extends {@code A.B.N}, to {@code I.X}.
   */
  @Test
  public void testFullyQualifiedSupertypeIsNotStubTypeWithSameBinaryName() throws Exception {
    String pkg = "org.checkerframework.framework.stub.qualifiedsupertypeownerchain";
    Path packageDir = testClassesDirectory(pkg);
    try {
      writeClassFiles(
          packageDir,
          pkg,
          "class A { static class B { static class N implements I {} } }"
              + " interface I { class X {} }",
          "A",
          "A$B",
          "A$B$N",
          "I",
          "I$X");
      String jaif =
          convert(
              "package " + pkg + ";",
              "class C extends " + pkg + ".A.B.N {",
              "  void m(X x) {}",
              "}",
              "class A$B {",
              "  static class N {",
              "    class X {}",
              "  }",
              "}");
      String pkgPath = pkg.replace('.', '/');
      assertMethod(jaif, "C", "m(L" + pkgPath + "/I$X;)V");
      assertNoMethod(jaif, "C", "m(L" + pkgPath + "/A$B$N$X;)V");
    } finally {
      deleteRecursively(packageDir);
    }
  }

  /**
   * A supertype name that a single-type import supplies denotes the type that the import names,
   * even if the stub file and the classpath declare different types with the same binary name. The
   * classpath member type {@code A.B.N} inherits {@code X} from the classpath interface {@code I}.
   * The stub file declares a top-level class {@code A$B} whose member type {@code N}, which has the
   * same binary name, declares its own {@code X}.
   *
   * <ul>
   *   <li>Via {@code import pkg.A.B.N;}, the name {@code N} denotes the classpath type.
   *   <li>Via {@code import r.B;}, where the stub class {@code r.B} extends the stub class {@code
   *       A$B}, the name {@code B.N} denotes the stub type, even though it is also the end of the
   *       canonical name {@code pkg.A.B.N} of the classpath type.
   * </ul>
   */
  @Test
  public void testImportedSupertypeWithBinaryNameOfStubAndClasspathType() throws Exception {
    String pkg = "org.checkerframework.framework.stub.importedsupertypeownerchain";
    Path packageDir = testClassesDirectory(pkg);
    try {
      writeClassFiles(
          packageDir,
          pkg,
          "public class A {"
              + " public static class B { public static class N implements I {} } }"
              + " interface I { class X {} }",
          "A",
          "A$B",
          "A$B$N",
          "I",
          "I$X");
      String pkgPath = pkg.replace('.', '/');
      String jaif =
          convert(
              "package q;",
              "import " + pkg + ".A.B.N;",
              "class C extends N {",
              "  void m(X x) {}",
              "}",
              "package " + pkg + ";",
              "public class A$B {",
              "  public static class N {",
              "    public static class X {}",
              "  }",
              "}");
      assertMethod(jaif, "C", "m(L" + pkgPath + "/I$X;)V");
      assertNoMethod(jaif, "C", "m(L" + pkgPath + "/A$B$N$X;)V");
      jaif =
          convert(
              "package q;",
              "import r.B;",
              "class C extends B.N {",
              "  void m(X x) {}",
              "}",
              "package r;",
              "public class B extends " + pkg + ".A$B {}",
              "package " + pkg + ";",
              "public class A$B {",
              "  public static class N {",
              "    public static class X {}",
              "  }",
              "}");
      assertMethod(jaif, "C", "m(L" + pkgPath + "/A$B$N$X;)V");
      assertNoMethod(jaif, "C", "m(L" + pkgPath + "/I$X;)V");
    } finally {
      deleteRecursively(packageDir);
    }
  }

  /**
   * A supertype name that denotes an inherited classpath member type does not denote a stub type
   * that merely has the same binary name. The classpath class {@code Sub} inherits {@code N} from
   * the member type {@code B} of {@code A}, and {@code N} inherits {@code X} from {@code I}. The
   * stub file declares a top-level class {@code A$B} whose member type {@code N}, which has the
   * same binary name, declares its own {@code X}. {@code X}, written in the body of a stub subclass
   * of {@code Sub.N}, denotes {@code I.X}, whether an import on demand or the package supplies
   * {@code Sub}.
   */
  @Test
  public void testInheritedSupertypeIsNotStubTypeWithSameBinaryName() throws Exception {
    String pkg = "org.checkerframework.framework.stub.inheritedsupertypeownerchain";
    Path packageDir = testClassesDirectory(pkg);
    try {
      writeClassFiles(
          packageDir,
          pkg,
          "public class Sub extends A.B {}"
              + " class A { public static class B { public static class N implements I {} } }"
              + " interface I { class X {} }",
          "Sub",
          "A",
          "A$B",
          "A$B$N",
          "I",
          "I$X");
      String jaif =
          convert(
              "package q;",
              "import " + pkg + ".*;",
              "class D extends Sub.N {",
              "  void m(X x) {}",
              "}",
              "package " + pkg + ";",
              "class C extends Sub.N {",
              "  void m(X x) {}",
              "}",
              "class A$B {",
              "  static class N {",
              "    class X {}",
              "  }",
              "}");
      String pkgPath = pkg.replace('.', '/');
      for (String className : new String[] {"C", "D"}) {
        assertMethod(jaif, className, "m(L" + pkgPath + "/I$X;)V");
        assertNoMethod(jaif, className, "m(L" + pkgPath + "/A$B$N$X;)V");
      }
    } finally {
      deleteRecursively(packageDir);
    }
  }

  /**
   * A stub type that merely has the binary name of a classpath member type that a supertype name
   * denotes does not replace that member type. The classpath class {@code Base} declares {@code
   * Deep}, which inherits {@code X} from {@code I}. The stub file declares an unrelated top-level
   * class {@code Base$Deep} that declares {@code X}. {@code X}, written in the body of a stub
   * subclass of {@code Base.Deep}, denotes {@code I.X}, whether the supertype name is qualified by
   * the classpath class {@code Base}, by its package as well, or is a member type that the stub
   * class {@code Holder} inherits from it. As a control, a stub declaration of the member type
   * {@code Deep} of {@code Base} does take precedence over the classpath class.
   */
  @Test
  public void testStubTypeWithBinaryNameOfClasspathMemberTypeDoesNotReplaceIt() throws Exception {
    String pkg = "org.checkerframework.framework.stub.binarynamecollision";
    Path packageDir = testClassesDirectory(pkg);
    try {
      writeClassFiles(
          packageDir,
          pkg,
          "interface I { class X {} }"
              + " class Base { static class Deep implements I {} }"
              + " class Sub extends Base {}",
          "I",
          "I$X",
          "Base",
          "Base$Deep",
          "Sub");
      String pkgPath = pkg.replace('.', '/');
      String jaif =
          convert(
              "package " + pkg + ";",
              "class Base$Deep { class X {} }",
              "class C extends Base.Deep {",
              "  void m(X x) {}",
              "}",
              "class E extends " + pkg + ".Base.Deep {",
              "  void m(X x) {}",
              "}",
              "class Holder extends Base {",
              "  class D extends Deep {",
              "    void m(X x) {}",
              "  }",
              "}");
      for (String className : new String[] {"C", "E", "Holder$D"}) {
        assertNoMethod(jaif, className, "m(L" + pkgPath + "/Base$Deep$X;)V");
        assertMethod(jaif, className, "m(L" + pkgPath + "/I$X;)V");
      }
      jaif =
          convert(
              "package " + pkg + ";",
              "class Base { static class Deep implements I { class X {} } }",
              "class Holder extends Sub {",
              "  class D extends Deep {",
              "    void m(X x) {}",
              "  }",
              "}");
      assertMethod(jaif, "Holder$D", "m(L" + pkgPath + "/Base$Deep$X;)V");
    } finally {
      deleteRecursively(packageDir);
    }
  }

  /**
   * A single-type import that supplies a supertype name shadows an import on demand that would
   * supply it too (JLS 6.4.1), even if both yield the same binary name. The classpath class {@code
   * Host} declares {@code A$B}, which declares {@code N}, which inherits {@code Marker} from {@code
   * I}. The stub file declares an unrelated top-level class {@code Host$A}, which declares {@code
   * B}, which declares {@code N}, which declares {@code Marker}. Both {@code N}s have the binary
   * name {@code Host$A$B$N}. Via {@code import pkg.Host$A.B.N;}, the supertype name {@code N}
   * denotes the stub type, whether or not {@code import pkg.Host.A$B.*;} follows.
   */
  @Test
  public void testSingleTypeImportOfSupertypeShadowsOnDemandImportOfSameBinaryName()
      throws Exception {
    String pkg = "org.checkerframework.framework.stub.supertypeimportprecedence";
    Path packageDir = testClassesDirectory(pkg);
    try {
      writeClassFiles(packageDir, pkg, "public interface I { class Marker {} }", "I", "I$Marker");
      writeClassFiles(
          packageDir,
          pkg,
          "public class Host {"
              + " public static class A$B { public static class N implements I {} } }",
          "Host",
          "Host$A$B",
          "Host$A$B$N");
      String pkgPath = pkg.replace('.', '/');
      String[] stubTypes = {
        "package " + pkg + ";",
        "public class Host$A {",
        "  public static class B {",
        "    public static class N {",
        "      public class Marker {}",
        "    }",
        "  }",
        "}"
      };
      for (boolean withOnDemandImport : new boolean[] {false, true}) {
        List<String> lines = new ArrayList<>();
        lines.add("package q;");
        lines.add("import " + pkg + ".Host$A.B.N;");
        if (withOnDemandImport) {
          lines.add("import " + pkg + ".Host.A$B.*;");
        }
        lines.add("class C extends N {");
        lines.add("  void m(Marker x) {}");
        lines.add("}");
        lines.addAll(Arrays.asList(stubTypes));
        String jaif = convert(lines.toArray(new String[0]));
        assertNoMethod(jaif, "C", "m(L" + pkgPath + "/I$Marker;)V");
        assertMethod(jaif, "C", "m(L" + pkgPath + "/Host$A$B$N$Marker;)V");
      }
    } finally {
      deleteRecursively(packageDir);
    }
  }

  /**
   * A stub member type that merely has the binary name of a classpath member type that a fully
   * qualified or imported supertype name denotes does not replace that member type, even though the
   * two have the same simple name. The classpath member type {@code Source.B.N} inherits {@code X}
   * from {@code I}. The stub file declares an unrelated top-level class {@code Source$B}, whose
   * member type {@code N} declares {@code X}. Both {@code N}s have the binary name {@code
   * Source$B$N}. {@code X}, written in the body of a stub subclass of {@code Source.B.N}, denotes
   * {@code I.X}. As a control, {@code Source$B.N} denotes the stub member type, so {@code X} in the
   * body of its subclass denotes that member type's {@code X}.
   */
  @Test
  public void testStubMemberTypeWithBinaryNameOfQualifiedClasspathMemberTypeDoesNotReplaceIt()
      throws Exception {
    String pkg = "org.checkerframework.framework.stub.qualifiedbinarynamecollision";
    Path packageDir = testClassesDirectory(pkg);
    try {
      writeClassFiles(
          packageDir,
          pkg,
          "interface I { class X {} }"
              + " public class Source {"
              + " public static class B { public static class N implements I {} } }",
          "I",
          "I$X",
          "Source",
          "Source$B",
          "Source$B$N");
      String pkgPath = pkg.replace('.', '/');
      String jaif =
          convert(
              "package " + pkg + ";",
              "public class Source$B {",
              "  public static class N {",
              "    public static class X {}",
              "  }",
              "}",
              "class C extends " + pkg + ".Source.B.N {",
              "  void m(X x) {}",
              "}",
              "package r;",
              "import " + pkg + ".*;",
              "class E extends Source.B.N {",
              "  void m(X x) {}",
              "}",
              "class G extends Source$B.N {",
              "  void m(X x) {}",
              "}");
      for (String className : new String[] {"C", "E"}) {
        assertNoMethod(jaif, className, "m(L" + pkgPath + "/Source$B$N$X;)V");
        assertMethod(jaif, className, "m(L" + pkgPath + "/I$X;)V");
      }
      assertMethod(jaif, "G", "m(L" + pkgPath + "/Source$B$N$X;)V");
    } finally {
      deleteRecursively(packageDir);
    }
  }

  /**
   * Cyclic inheritance, which is illegal, does not make a resolution within a search for an
   * inherited member type depend on the order of the converter's lookups. A search of {@code A} for
   * {@code N} resolves the supertype {@code p.B.M} of {@code A}, and that resolution is cut short
   * at {@code A}, whether or not {@code p.B.M} was resolved earlier.
   */
  @Test
  public void testResolutionWithinSearchIsIndependentOfOrder() throws Exception {
    // `p.B.M` is resolved first.
    String jaif =
        convert(
            "package p;",
            "interface I {",
            "  interface M {",
            "    class N {}",
            "  }",
            "}",
            "interface A extends I, p.B.M {}",
            "class B implements A {}",
            "class Use {",
            "  void first(p.B.M x) {}",
            "  void second(A.N x) {}",
            "}");
    assertMethod(jaif, "Use", "first(Lp/I$M;)V");
    assertMethod(jaif, "Use", "second(Lp/A$N;)V");

    jaif =
        convert(
            "package p;",
            "interface I {",
            "  interface M {",
            "    class N {}",
            "  }",
            "}",
            "interface A extends I, p.B.M {}",
            "class B implements A {}",
            "class Use {",
            "  void second(A.N x) {}",
            "}");
    assertMethod(jaif, "Use", "second(Lp/A$N;)V");
  }

  /**
   * A type inherits the member types that the stub file declares in a supertype that the stub
   * file's declaration of the type omits, but that the classpath type has.
   */
  @Test
  public void testStubMemberTypeOfSupertypeOmittedByStub() throws Exception {
    String jaif =
        convert(
            "package q;",
            "abstract class C extends java.util.HashMap {",
            "  void m(Extra x) {}",
            "}",
            "package java.util;",
            "public class HashMap<K, V> {}",
            "public abstract class AbstractMap<K, V> {",
            "  public static class Extra {}",
            "}");
    assertMethod(jaif, "C", "m(Ljava/util/AbstractMap$Extra;)V");
  }

  /**
   * A stub declaration that names a superclass does not omit its superclass, so a search for an
   * inherited member type does not search the superclass of the classpath class, even if it differs
   * from the one that the stub declaration names. The stub file declares {@code java.util.HashMap}
   * to extend {@code java.util.Other}, which has no member type {@code Extra}, so an import on
   * demand supplies {@code Extra}.
   */
  @Test
  public void testStubSuperclassReplacesClasspathSuperclass() throws Exception {
    String jaif =
        convert(
            "package q;",
            "import r.*;",
            "abstract class C extends java.util.HashMap {",
            "  void m(Extra x) {}",
            "}",
            "package java.util;",
            "public class HashMap<K, V> extends Other {}",
            "public class Other {}",
            "public abstract class AbstractMap<K, V> {",
            "  public static class Extra {}",
            "}",
            "package r;",
            "public class Extra {}");
    assertMethod(jaif, "C", "m(Lr/Extra;)V");
  }

  /**
   * A stub declaration that has the binary name of a supertype that the stub file's declaration of
   * a type omits, but that is declared differently, does not replace the supertype in a search of
   * the classpath type's supertypes. The stub file declares {@code dollar.InnerSub} without its
   * superclass. On the classpath, {@code dollar.InnerSub} extends the top-level class {@code
   * dollar.Outer$Inner}, whose member type {@code Deep} is package-private, rather than a member
   * type {@code Inner} of a class {@code dollar.Outer}.
   */
  @Test
  public void testStubDeclarationDeclaredDifferentlyThanOmittedClasspathSupertype()
      throws Exception {
    String jaif =
        convert(
            "package org.checkerframework.framework.stub.dollar;",
            "class C extends InnerSub {",
            "  void m(Deep x) {}",
            "}",
            "public class InnerSub {}",
            "class Outer {",
            "  static class Inner {",
            "    private static class Deep {}",
            "  }",
            "}");
    assertMethod(jaif, "C", "m(Lorg/checkerframework/framework/stub/dollar/Outer$Inner$Deep;)V");

    // The stub declaration of `InnerSub` names the stub member type `Outer.Inner` as its
    // superclass.  A class has only one superclass, so the stub declaration replaces the classpath
    // superclass `Outer$Inner`, and the converter does not search `Outer$Inner`, even though
    // `Outer.Inner` merely has its binary name.  The member type `Deep` of the stub member type is
    // private, so it is not inherited.  The converter finds no type named `Deep`, so it guesses
    // that `Deep` is in the stub file's package.
    jaif =
        convert(
            "package org.checkerframework.framework.stub.dollar;",
            "class C extends InnerSub {",
            "  void m(Deep x) {}",
            "}",
            "public class InnerSub extends Outer.Inner {}",
            "class Outer {",
            "  static class Inner {",
            "    private static class Deep {}",
            "  }",
            "}");
    assertNoMethod(jaif, "C", "m(Lorg/checkerframework/framework/stub/dollar/Outer$Inner$Deep;)V");
    assertMethod(jaif, "C", "m(Lorg/checkerframework/framework/stub/dollar/Deep;)V");

    // The stub file declares both the member type `Outer.Inner`, which is unrelated to the
    // classpath superclass `Outer$Inner`, and the top-level class `Outer$Inner`, which is that
    // superclass.  The search skips the former and uses the latter, which declares `Extra`.
    jaif =
        convert(
            "package org.checkerframework.framework.stub.dollar;",
            "class C extends InnerSub {",
            "  void m(Extra x) {}",
            "}",
            "public class InnerSub {}",
            "class Outer {",
            "  static class Inner {}",
            "}",
            "class Outer$Inner {",
            "  public static class Extra {}",
            "}");
    assertMethod(jaif, "C", "m(Lorg/checkerframework/framework/stub/dollar/Outer$Inner$Extra;)V");
  }

  /**
   * A search of a classpath supertype that a stub declaration omits or names, but that the stub
   * file does not declare, uses the stub file's declarations of the classpath supertypes beyond it.
   * On the classpath, {@code LinkedHashMap} extends {@code HashMap}, which extends {@code
   * AbstractMap}. The stub file declares {@code AbstractMap} with a member type {@code Extra}, but
   * it does not declare {@code HashMap}.
   */
  @Test
  public void testStubMemberTypeBeyondClasspathOnlySupertype() throws Exception {
    // The stub declaration of `LinkedHashMap` omits its superclass `HashMap`.
    String jaif =
        convert(
            "package q;",
            "abstract class C extends java.util.LinkedHashMap {",
            "  void m(Extra x) {}",
            "}",
            "package java.util;",
            "public class LinkedHashMap<K, V> {}",
            "public abstract class AbstractMap<K, V> {",
            "  public static class Extra {}",
            "}");
    assertMethod(jaif, "C", "m(Ljava/util/AbstractMap$Extra;)V");

    // The stub file does not declare `LinkedHashMap`, which `C` names as its superclass.
    jaif =
        convert(
            "package q;",
            "abstract class C extends java.util.LinkedHashMap {",
            "  void m(Extra x) {}",
            "}",
            "package java.util;",
            "public abstract class AbstractMap<K, V> {",
            "  public static class Extra {}",
            "}");
    assertMethod(jaif, "C", "m(Ljava/util/AbstractMap$Extra;)V");
  }

  /**
   * A qualified name can pass through a member type that a stub type inherits through a classpath
   * class that the stub file does not declare. If the stub file declares that member type, then the
   * name can denote a member type that only the stub file declares in it. The stub class {@code
   * Holder} extends {@code HashMap}, which the stub file does not declare, and which inherits
   * {@code SimpleEntry} from {@code AbstractMap}. An import on demand must use the canonical name
   * of a type (JLS 7.5.2), so {@code import p.Holder.SimpleEntry.*;} makes no type available.
   */
  @Test
  public void testOnDemandImportOwnerInheritedThroughClasspathOnlySupertype() throws Exception {
    String jaif =
        convert(
            "package q;",
            "import p.Holder.SimpleEntry.*;",
            "import r.*;",
            "class C {",
            "  void m(X x) {}",
            "  void o(p.Holder.SimpleEntry.X x) {}",
            "}",
            "package p;",
            "public class Holder extends java.util.HashMap {}",
            "package java.util;",
            "public abstract class AbstractMap<K, V> {",
            "  public static class SimpleEntry<K, V> {",
            "    public static class X {}",
            "  }",
            "}",
            "package r;",
            "public class X {}");
    assertMethod(jaif, "C", "m(Lr/X;)V");
    assertMethod(jaif, "C", "o(Ljava/util/AbstractMap$SimpleEntry$X;)V");
  }

  /**
   * A protected stub member type, like a private one, is inaccessible to an import on demand in
   * another package, even if the classpath class with the same binary name is accessible. So a
   * later import on demand supplies the name.
   */
  @Test
  public void testOnDemandImportOfProtectedStubMemberTypeThatIsAccessibleOnClasspath()
      throws Exception {
    String jaif =
        convert(
            "package q;",
            "import java.util.AbstractMap.*;",
            "import r.*;",
            "class C {",
            "  void m(SimpleEntry x) {}",
            "}",
            "package java.util;",
            "public abstract class AbstractMap<K, V> {",
            "  protected static class SimpleEntry {}",
            "}",
            "package r;",
            "public class SimpleEntry {}");
    assertMethod(jaif, "C", "m(Lr/SimpleEntry;)V");
  }

  /**
   * If no import on demand makes available a type that a name names, then the converter guesses the
   * binary name from an inaccessible stub declaration that an import on demand names. The member
   * type exists only in the stub file, so no class on the classpath could supply the binary name.
   */
  @Test
  public void testOnDemandImportOfInaccessibleStubMemberTypeOnly() throws Exception {
    String jaif =
        convert(
            "package q;",
            "import java.util.AbstractMap.*;",
            "class C {",
            "  void m(StubOnlyEntry x) {}",
            "}",
            "package java.util;",
            "public abstract class AbstractMap<K, V> {",
            "  private static class StubOnlyEntry {}",
            "}");
    assertMethod(jaif, "C", "m(Ljava/util/AbstractMap$StubOnlyEntry;)V");
  }

  /**
   * An import on demand of a package that has a stub-declared type does not make available a
   * guessed member type of it, even if the classpath has a class with the guessed binary name. The
   * stub file declares {@code dollar.Foo} without a member type {@code Bar}, and the classpath has
   * the unrelated top-level class {@code dollar.Foo$Bar}. So a later import on demand supplies
   * {@code Foo.Bar}.
   */
  @Test
  public void testOnDemandImportOfStubTypeDoesNotUseUnrelatedClassWithGuessedName()
      throws Exception {
    String jaif =
        convert(
            "package q;",
            "import org.checkerframework.framework.stub.dollar.*;",
            "import r.*;",
            "class C {",
            "  void m(Foo.Bar x) {}",
            "}",
            "package org.checkerframework.framework.stub.dollar;",
            "public class Foo {}",
            "package r;",
            "public class Foo {",
            "  public static class Bar {}",
            "}");
    assertMethod(jaif, "C", "m(Lr/Foo$Bar;)V");
  }

  /**
   * An import on demand of a package that has a classpath type does not make available a guessed
   * member type of it, even if the classpath has a class with the guessed binary name. The
   * classpath class {@code dollar.Holder} declares no member type {@code Unrelated}, and the
   * classpath has the unrelated top-level class {@code dollar.Holder$Unrelated}. So a later import
   * on demand supplies {@code Holder.Unrelated}.
   */
  @Test
  public void testOnDemandImportOfClasspathTypeDoesNotUseUnrelatedClassWithGuessedName()
      throws Exception {
    String jaif =
        convert(
            "package q;",
            "import org.checkerframework.framework.stub.dollar.*;",
            "import r.*;",
            "class C {",
            "  void m(Holder.Unrelated x) {}",
            "}",
            "package r;",
            "public class Holder {",
            "  public static class Unrelated {}",
            "}");
    assertMethod(jaif, "C", "m(Lr/Holder$Unrelated;)V");
  }

  /**
   * A guess from an accessible stub declaration takes precedence over a guess from an inaccessible
   * stub declaration, even if the import on demand that names the inaccessible declaration comes
   * first.
   */
  @Test
  public void testOnDemandImportGuessPrefersAccessibleStubDeclaration() throws Exception {
    String jaif =
        convert(
            "package q;",
            "import java.util.AbstractMap.*;",
            "import r.*;",
            "class C {",
            "  void m(SimpleEntry.Missing x) {}",
            "}",
            "package java.util;",
            "public abstract class AbstractMap<K, V> {",
            "  private static class SimpleEntry {}",
            "}",
            "package r;",
            "public class SimpleEntry {}");
    assertMethod(jaif, "C", "m(Lr/SimpleEntry$Missing;)V");
  }

  /**
   * An inaccessible stub member type that an import on demand names does not shadow the package
   * that the first identifier of a fully qualified name names, so the converter does not guess a
   * binary name from it for a fully qualified name.
   */
  @Test
  public void testOnDemandImportGuessFromInaccessibleStubDeclarationDoesNotShadowPackage()
      throws Exception {
    String jaif =
        convert(
            "package q;",
            "import r.Outer.*;",
            "class C {",
            "  void m(java.lang.String x) {}",
            "  void n(java.Missing x) {}",
            "}",
            "package r;",
            "public class Outer {",
            "  private static class java {}",
            "}");
    assertMethod(jaif, "C", "m(Ljava/lang/String;)V");
    // A name that no type has still gets a guess from the inaccessible stub declaration.
    assertMethod(jaif, "C", "n(Lr/Outer$java$Missing;)V");
  }

  /**
   * A name that the converter guesses from a stub declaration via an earlier import on demand does
   * not shadow a type that a later import on demand makes available. The guess is used only if no
   * import on demand makes available a type with the resulting name.
   */
  @Test
  public void testOnDemandImportGuessDoesNotShadowLaterImport() throws Exception {
    String jaif =
        convert(
            "package q;",
            "import p.*;",
            "import java.util.*;",
            "class C {",
            "  void m(AbstractMap.SimpleEntry e) {}",
            "  void n(AbstractMap.Missing x) {}",
            "}",
            "package p;",
            "public class AbstractMap {}");
    assertMethod(jaif, "C", "m(Ljava/util/AbstractMap$SimpleEntry;)V");
    assertMethod(jaif, "C", "n(Lp/AbstractMap$Missing;)V");
  }

  /**
   * An import on demand of a package makes available its top-level types, not a member type whose
   * binary name without its package is written as one identifier, such as {@code Map$Entry}. A
   * top-level type whose name contains {@code $} is available.
   */
  @Test
  public void testOnDemandImportOfPackageOmitsMemberTypeBinaryName() throws Exception {
    String jaif =
        convert(
            "package q;",
            "import java.util.*;",
            "import org.checkerframework.framework.stub.dollar.*;",
            "import r.*;",
            "class C {",
            "  void m(Map$Entry e) {}",
            "  void n(Map.Entry e) {}",
            "  void o(Foo$Bar x) {}",
            "}",
            "package r;",
            "public class Map$Entry {}");
    assertMethod(jaif, "C", "m(Lr/Map$Entry;)V");
    assertMethod(jaif, "C", "n(Ljava/util/Map$Entry;)V");
    assertMethod(jaif, "C", "o(Lorg/checkerframework/framework/stub/dollar/Foo$Bar;)V");
  }

  /**
   * A detached type declaration, which is in no compilation unit, is in the package that the
   * converter's constructor received.
   */
  @Test
  public void testDetachedDeclarationUsesConstructorPackage() {
    AScene scene = new AScene();
    ToIndexFileConverter detachedConverter =
        new ToIndexFileConverter(
            StaticJavaParser.parsePackageDeclaration("package p;"),
            Collections.emptyList(),
            scene,
            Collections.emptyMap());
    TypeDeclaration<?> decl =
        StaticJavaParser.parseTypeDeclaration("class C { class N {} void m(N x) {} }");
    decl.accept(detachedConverter, scene.classes.getVivify("p.C"));
    Assert.assertNotNull(scene.classes.get("p.C").methods.get("m(Lp/C$N;)V"));
  }

  /** A method's JVML descriptor uses the binary name of an inherited member type. */
  @Test
  public void testInheritedNestedClass() throws Exception {
    String jaif =
        convert(
            "package mypackage;",
            "class MySuperClass {",
            "  class MyNestedClass {}",
            "}",
            "interface MyInterface {",
            "  class MyInterfaceNestedClass {}",
            "}",
            "class MyMiddleClass extends MySuperClass implements MyInterface {}",
            "class MyClass extends MyMiddleClass {",
            "  void myMethod(MyNestedClass c, MyInterfaceNestedClass i) {}",
            "  void myOtherMethod(MyMiddleClass.MyNestedClass c) {}",
            "}");
    assertMethod(
        jaif,
        "MyClass",
        "myMethod(Lmypackage/MySuperClass$MyNestedClass;"
            + "Lmypackage/MyInterface$MyInterfaceNestedClass;)V");
    assertMethod(jaif, "MyClass", "myOtherMethod(Lmypackage/MySuperClass$MyNestedClass;)V");
  }

  /**
   * The converter resolves a simple name to a member type that the class inherits from a class on
   * the classpath.
   */
  @Test
  public void testInheritedNestedClassOnClasspath() throws Exception {
    String jaif =
        convert(
            "package mypackage;",
            "import java.util.HashMap;",
            "class MyClass extends HashMap {",
            "  void myMethod(Entry e) {}",
            "}");
    assertMethod(jaif, "MyClass", "myMethod(Ljava/util/Map$Entry;)V");
  }

  /**
   * The converter resolves a simple name to a member type that the class inherits from a class on
   * the classpath, through a supertype that the stub file declares.
   */
  @Test
  public void testIndirectlyInheritedNestedClassOnClasspath() throws Exception {
    String jaif =
        convert(
            "package mypackage;",
            "import java.util.HashMap;",
            "class MyMiddleClass extends HashMap {}",
            "class MyClass extends MyMiddleClass {",
            "  void myMethod(Entry e) {}",
            "}");
    assertMethod(jaif, "MyClass", "myMethod(Ljava/util/Map$Entry;)V");
  }

  /**
   * The converter resolves a simple name to a member type that the class inherits from an interface
   * on the classpath, through a chain of supertypes that the stub file declares.
   */
  @Test
  public void testIndirectlyInheritedNestedClassOnClasspathViaInterface() throws Exception {
    String jaif =
        convert(
            "package mypackage;",
            "interface MyInterface extends java.util.Map {}",
            "abstract class MyMiddleClass implements MyInterface {}",
            "abstract class MyClass extends MyMiddleClass {",
            "  void myMethod(Entry e) {}",
            "}");
    assertMethod(jaif, "MyClass", "myMethod(Ljava/util/Map$Entry;)V");
  }

  /**
   * A class inherits a member type from a superclass that the stub file names by a
   * package-qualified name.
   */
  @Test
  public void testInheritedThroughPackageQualifiedSuperclass() throws Exception {
    String jaif =
        convert(
            "package mypackage;",
            "class Parent {",
            "  class Nested {}",
            "}",
            "class Child extends mypackage.Parent {",
            "  void myMethod(Nested n) {}",
            "}");
    assertMethod(jaif, "Child", "myMethod(Lmypackage/Parent$Nested;)V");
  }

  /** A class's own member types are not in scope in its {@code extends} clause. */
  @Test
  public void testSupertypeIsResolvedOutsideClassBody() throws Exception {
    String jaif =
        convert(
            "package mypackage;",
            "class MySuperClass {",
            "  class MyNestedClass {}",
            "}",
            "class MyClass extends MySuperClass {",
            "  static class MySuperClass {}",
            "  void myMethod(MyNestedClass c) {}",
            "}");
    assertMethod(jaif, "MyClass", "myMethod(Lmypackage/MySuperClass$MyNestedClass;)V");
  }

  /**
   * A member type that a class inherits from a class on the classpath shadows a type that the stub
   * file declares in an enclosing scope.
   */
  @Test
  public void testInheritedMemberTypeShadowsTopLevelStubType() throws Exception {
    String jaif =
        convert(
            "package mypackage;",
            "class Entry {}",
            "abstract class MyClass extends java.util.AbstractMap {",
            "  void myMethod(Entry e) {}",
            "}");
    assertMethod(jaif, "MyClass", "myMethod(Ljava/util/Map$Entry;)V");
  }

  /** A class does not inherit a package-private member type of a class in another package. */
  @Test
  public void testPackagePrivateMemberTypeIsNotInherited() throws Exception {
    // java.util.TreeMap declares a package-private member type named Entry, which hides
    // java.util.Map.Entry in TreeMap.  MyClass inherits Map.Entry from its own superinterface.
    String jaif =
        convert(
            "package mypackage;",
            "class MyClass extends java.util.TreeMap implements java.util.Map {",
            "  void myMethod(Entry e) {}",
            "}");
    assertMethod(jaif, "MyClass", "myMethod(Ljava/util/Map$Entry;)V");
  }

  /**
   * A class does not inherit a package-private member type through a superclass in another package,
   * even though the class is in the member type's package: the inheritance path leaves the member
   * type's package and returns to it. The class names the member type by a simple name.
   */
  @Test
  public void testPackagePrivateMemberTypeIsNotInheritedThroughOtherPackage() throws Exception {
    // Middle, in package inheritanceb, inherits Inner from I but not from Base, whose Inner is
    // package-private in package inheritancea.
    String jaif =
        convert(
            "package org.checkerframework.framework.stub.inheritancea;",
            "class MyClass extends org.checkerframework.framework.stub.inheritanceb.Middle {",
            "  void myMethod(Inner i) {}",
            "}");
    assertMethod(
        jaif, "MyClass", "myMethod(Lorg/checkerframework/framework/stub/inheritanceb/I$Inner;)V");
  }

  /**
   * A member type of a detached type declaration, which is in no compilation unit, inherits the
   * member types of a supertype that its header names by a simple name.
   */
  @Test
  public void testDetachedDeclarationInheritsFromSupertypeNamedBySimpleName() {
    AScene scene = new AScene();
    ToIndexFileConverter detachedConverter =
        new ToIndexFileConverter(
            StaticJavaParser.parsePackageDeclaration("package p;"),
            Collections.emptyList(),
            scene,
            Collections.emptyMap());
    TypeDeclaration<?> decl =
        StaticJavaParser.parseTypeDeclaration(
            "class C { static class B { static class N {} } static class D extends B {}"
                + " void m(D.N x) {} }");
    decl.accept(detachedConverter, scene.classes.getVivify("p.C"));
    Assert.assertNotNull(scene.classes.get("p.C").methods.get("m(Lp/C$B$N;)V"));
  }

  /**
   * A class's member types are not in scope in the class's header, such as in the bounds of its
   * type parameters, but they are in scope in its body.
   */
  @Test
  public void testMemberTypeNotInScopeInClassTypeParameterBound() throws Exception {
    String jaif =
        convert(
            "package p;",
            "class C<T extends Number> {",
            "  static class Number {}",
            "  void m(T x) {}",
            "  <U extends Number> void m2(U x) {}",
            "}");
    assertMethod(jaif, "C", "m(Ljava/lang/Number;)V");
    assertMethod(jaif, "C", "m2(Lp/C$Number;)V");
  }

  /**
   * In an unresolvable name, an identifier that starts with an uppercase letter is assumed to be a
   * class name and one that starts with a lowercase letter is assumed to be a package name.
   */
  @Test
  public void testUnresolvedQualifiedType() throws Exception {
    String jaif =
        convert(
            "package mypackage;",
            "class MyClass {",
            "  void myMethod(MyOtherClass.MyNestedClass c, other.pkg.MyOtherClass o) {}",
            "}");
    assertMethod(
        jaif,
        "MyClass",
        "myMethod(Lmypackage/MyOtherClass$MyNestedClass;Lother/pkg/MyOtherClass;)V");
  }

  /**
   * In an unresolvable name, an identifier that starts with an uppercase letter is assumed to be a
   * class name even if that letter is a supplementary character, which a Java string represents as
   * two chars. U+10400 is an uppercase letter.
   */
  @Test
  public void testUnresolvedQualifiedTypeWithSupplementaryCharacter() throws Exception {
    String jaif =
        convert("package mypackage;", "class MyClass {", "  void m(\uD801\uDC00.Inner x) {}", "}");
    assertMethod(jaif, "MyClass", "m(Lmypackage/\uD801\uDC00$Inner;)V");
  }

  /**
   * If the first identifier of an unresolvable name names a type that is not in the stub file's
   * package, the converter does not guess that the name refers to that package.
   */
  @Test
  public void testUnresolvedMemberOfTypeInAnotherPackage() throws Exception {
    String jaif =
        convert(
            "package mypackage;",
            "import java.util.*;",
            "class MyClass {",
            "  void m(String.Missing x) {}",
            "  void n(ArrayList.Missing x) {}",
            "}");
    assertMethod(jaif, "MyClass", "m(LString/Missing;)V");
    assertMethod(jaif, "MyClass", "n(LArrayList/Missing;)V");
  }

  /** A single-type import qualifies an unresolvable name, including a nested one. */
  @Test
  public void testUnresolvedImportedType() throws Exception {
    String jaif =
        convert(
            "package mypackage;",
            "import other.pkg.MyOtherClass;",
            "class MyClass {",
            "  void myMethod(MyOtherClass c, MyOtherClass.MyNestedClass n) {}",
            "}");
    assertMethod(
        jaif,
        "MyClass",
        "myMethod(Lother/pkg/MyOtherClass;Lother/pkg/MyOtherClass$MyNestedClass;)V");
  }

  /**
   * A single-type import determines the type that a name refers to, even if the imported type is
   * not on the classpath and a type of the same name is in {@code java.lang}.
   */
  @Test
  public void testUnloadableSingleTypeImportShadowsJavaLang() throws Exception {
    String jaif =
        convert(
            "package mypackage;",
            "import other.pkg.Module;",
            "class MyClass {",
            "  void myMethod(Module m) {}",
            "}");
    assertMethod(jaif, "MyClass", "myMethod(Lother/pkg/Module;)V");
  }

  /**
   * A stub file that declares a cyclic inheritance hierarchy, which is not legal Java, does not
   * cause infinite recursion while resolving an inherited member type.
   */
  @Test
  public void testCyclicInheritanceOfNestedClassOnClasspath() throws Exception {
    String jaif =
        convert(
            "package mypackage;",
            "class MyFirstClass extends MySecondClass {}",
            "class MySecondClass extends MyFirstClass {",
            "  void myMethod(Entry e) {}",
            "}");
    assertMethod(jaif, "MySecondClass", "myMethod(Lmypackage/Entry;)V");
  }

  /**
   * In a stub file that declares a cyclic inheritance hierarchy, which is not legal Java, a search
   * for a member type of a classpath counterpart, which the cycle cuts short, does not prevent a
   * later search from finding that member type. Here, the search for {@code X.Entry} searches
   * {@code Y}, and that search of {@code Y} is cut short when it reaches {@code X} again, so it
   * does not find {@code Entry}. The search of {@code X} then finds {@code Entry} in the classpath
   * counterpart of {@code java.util.Map}. The search for {@code W.Entry} searches {@code Y} again,
   * and finds {@code Entry} via {@code X}.
   */
  @Test
  public void testCyclicInheritanceCutsShortSearchOfClasspathCounterpart() throws Exception {
    String jaif =
        convert(
            "package java.util;",
            "interface Map {}",
            "package p;",
            "interface X extends Y, java.util.Map {}",
            "interface Y extends X {}",
            "interface W extends Y {}",
            "class MyClass {",
            "  void myMethod(X.Entry x, W.Entry w) {}",
            "}");
    assertMethod(jaif, "MyClass", "myMethod(Ljava/util/Map$Entry;Ljava/util/Map$Entry;)V");
  }

  /**
   * A qualified name whose later identifiers the stub file omits is resolved within the classpath
   * counterpart of the stub file's declaration.
   */
  @Test
  public void testQualifiedNameIsResolvedWithinClasspathCounterpart() throws Exception {
    // java.util.AbstractMap inherits Entry from java.util.Map.
    String jaif =
        convert(
            "package java.util;",
            "abstract class AbstractMap {}",
            "class MyClass {",
            "  void myMethod(AbstractMap.Entry e) {}",
            "}");
    assertMethod(jaif, "MyClass", "myMethod(Ljava/util/Map$Entry;)V");
  }

  /** A member type that the stub file omits from the enclosing class is found on the classpath. */
  @Test
  public void testOmittedMemberTypeOfEnclosingClass() throws Exception {
    // java.util.HashMap declares a package-private member type named Node.
    String jaif =
        convert("package java.util;", "class HashMap {", "  void myMethod(Node n) {}", "}");
    assertMethod(jaif, "HashMap", "myMethod(Ljava/util/HashMap$Node;)V");
  }

  /**
   * A member type that the stub file omits from a supertype that the stub file declares, but that
   * the supertype's classpath counterpart declares, is inherited. It hides the member types of the
   * same name in the supertypes of that supertype.
   */
  @Test
  public void testOmittedMemberTypeOfStubSupertypeHidesInheritedMemberType() throws Exception {
    // PublicMiddle declares a member type N that hides Base.N.
    String jaif =
        convert(
            "package org.checkerframework.framework.stub.hiding;",
            "class PublicMiddle extends Base {}",
            "class C extends PublicMiddle {",
            "  void m(N n) {}",
            "}",
            "class Use { void m(C.N n) {} }");
    assertMethod(jaif, "C", "m(Lorg/checkerframework/framework/stub/hiding/PublicMiddle$N;)V");
    assertMethod(jaif, "Use", "m(Lorg/checkerframework/framework/stub/hiding/PublicMiddle$N;)V");

    // A subclass in another package inherits the public PublicMiddle.N, but not the private
    // Middle.N.
    jaif =
        convert(
            "package p;",
            "class C extends org.checkerframework.framework.stub.hiding.PublicMiddle {}",
            "class D extends org.checkerframework.framework.stub.hiding.Middle",
            "    implements org.checkerframework.framework.stub.hiding.I {}",
            "class Use {",
            "  void m(C.N n) {}",
            "  void m(D.N n) {}",
            "}",
            "package org.checkerframework.framework.stub.hiding;",
            "public class PublicMiddle extends Base {}",
            "public class Middle extends Base {}");
    assertMethod(jaif, "Use", "m(Lorg/checkerframework/framework/stub/hiding/PublicMiddle$N;)V");
    assertMethod(jaif, "Use", "m(Lorg/checkerframework/framework/stub/hiding/I$N;)V");
  }

  /**
   * A member type that the classpath counterpart of a class declares shadows a member type that the
   * class inherits from a supertype that the stub file declares.
   */
  @Test
  public void testCounterpartMemberTypeShadowsInheritedStubMemberType() throws Exception {
    // java.util.HashMap declares a package-private member type named Node.
    String jaif =
        convert(
            "package java.util;",
            "class MySuper {",
            "  static class Node {}",
            "}",
            "class HashMap extends MySuper {",
            "  void myMethod(Node n) {}",
            "}",
            "class MyClass {",
            "  void myMethod(HashMap.Node n) {}",
            "}");
    assertMethod(jaif, "HashMap", "myMethod(Ljava/util/HashMap$Node;)V");
    assertMethod(jaif, "MyClass", "myMethod(Ljava/util/HashMap$Node;)V");
  }

  /**
   * A missing member of a stub-declared type has the same binary name whether or not the name is
   * qualified by the stub file's package.
   */
  @Test
  public void testPackageQualifiedMissingMemberType() throws Exception {
    String jaif =
        convert(
            "package p;",
            "class B {}",
            "class MyClass {",
            "  void myMethod(B.Missing x) {}",
            "  void myOtherMethod(p.B.Missing x) {}",
            "}");
    assertMethod(jaif, "MyClass", "myMethod(Lp/B$Missing;)V");
    assertMethod(jaif, "MyClass", "myOtherMethod(Lp/B$Missing;)V");
  }

  /** A cyclic bound, which is illegal, does not make the converter recurse forever. */
  @Test
  public void testCyclicTypeVariableBound() throws Exception {
    String jaif =
        convert(
            "package p;",
            "class MyClass {",
            "  <T extends U, U extends T> void myMethod(T t, U u) {}",
            "  <V extends V> void myOtherMethod(V v) {}",
            "}");
    assertMethod(jaif, "MyClass", "myMethod(Ljava/lang/Object;Ljava/lang/Object;)V");
    assertMethod(jaif, "MyClass", "myOtherMethod(Ljava/lang/Object;)V");
  }

  /**
   * A single-type import shadows a type of the same package that another compilation unit of the
   * stub file declares.
   */
  @Test
  public void testSingleTypeImportShadowsStubFileTypeOfSamePackage() throws Exception {
    String jaif =
        convert(
            "package p;",
            "class List {}",
            "package p;",
            "import java.util.List;",
            "class MyClass {",
            "  void m(List l) {}",
            "}");
    assertMethod(jaif, "MyClass", "m(Ljava/util/List;)V");
  }

  /** A single-type import that does not match a name does not prevent resolving the name. */
  @Test
  public void testResolveAfterNonMatchingImport() throws Exception {
    String jaif =
        convert(
            "package p;",
            "import java.util.List;",
            "import org.checkerframework.framework.stub.ToIndexFileConverter;",
            "class MyClass {",
            "  void myMethod(ToIndexFileConverter c) {}",
            "}");
    assertMethod(
        jaif, "MyClass", "myMethod(Lorg/checkerframework/framework/stub/ToIndexFileConverter;)V");
  }

  /** Each top-level type of a compilation unit is converted. */
  @Test
  public void testSeveralTopLevelTypes() throws Exception {
    String jaif =
        convert(
            "package p;",
            "import java.util.List;",
            "class MyClass {",
            "  void myMethod(List l) {}",
            "}",
            "class MyOtherClass {",
            "  void myOtherMethod(List l) {}",
            "}");
    assertMethod(jaif, "MyClass", "myMethod(Ljava/util/List;)V");
    assertMethod(jaif, "MyOtherClass", "myOtherMethod(Ljava/util/List;)V");
  }

  /** A varargs parameter's JVML descriptor is an array type. */
  @Test
  public void testVarargsDescriptor() throws Exception {
    String jaif =
        convert(
            "package p;",
            "class MyClass {",
            "  MyClass(int i, String... ss) {}",
            "  void myMethod(Number... ns) {}",
            "  void myOtherMethod(CharSequence[]... ss) {}",
            "}");
    assertMethod(jaif, "MyClass", "<init>(I[Ljava/lang/String;)V");
    assertMethod(jaif, "MyClass", "myMethod([Ljava/lang/Number;)V");
    assertMethod(jaif, "MyClass", "myOtherMethod([[Ljava/lang/CharSequence;)V");
  }

  /**
   * An annotation that precedes a parameter's type, and whose annotation interface cannot be
   * loaded, is recorded as a declaration annotation.
   */
  @Test
  public void testParameterDeclarationAnnotation() throws Exception {
    AField param =
        firstParameter(
            "m(Ljava/lang/String;)V", "package p;", "class C {", "  void m(@A String s) {}", "}");
    Assert.assertNotNull("@A was not recorded on the parameter", param.lookup("A"));
  }

  /**
   * The annotations of a varargs parameter are recorded: one that precedes the type, and whose
   * annotation interface cannot be loaded, as a declaration annotation, one within the element type
   * on the array's component type, and one that precedes the {@code ...} on the array type.
   */
  @Test
  public void testVarargsParameterAnnotations() throws Exception {
    AField param =
        firstParameter(
            "m([Ljava/lang/String;)V",
            "package p;",
            "class C {",
            "  void m(@A java.lang.@B String @C ... args) {}",
            "}");
    Assert.assertNotNull("@A was not recorded on the parameter", param.lookup("A"));
    Assert.assertNotNull("@C was not recorded on the array type", param.type.lookup("C"));
    Assert.assertNull("@B was recorded on the array type", param.type.lookup("B"));
    ATypeElement componentType = param.type.innerTypes.get(Arrays.asList(arrayElement));
    Assert.assertNotNull("no scene element for the component type", componentType);
    Assert.assertNotNull("@B was not recorded on the component type", componentType.lookup("B"));
    Assert.assertNull("@C was recorded on the component type", componentType.lookup("C"));
  }

  /**
   * An annotation that precedes a parameter's type is recorded as a declaration annotation or as a
   * type annotation, according to its {@code @Target}. As a type annotation, it applies to the
   * innermost component type of an array type, whether or not the parameter is varargs.
   */
  @Test
  public void testParameterAnnotationTargets() throws Exception {
    String[] stubFileLines = {
      "package p;",
      "import org.checkerframework.checker.nullness.qual.Nullable;",
      "class C {",
      "  void m1(@Nullable @Deprecated String s) {}",
      "  void m2(@Nullable @Deprecated String[][] a) {}",
      "  void m3(@Nullable @Deprecated String... a) {}",
      "}"
    };
    List<TypePathEntry> oneLevel = Arrays.asList(arrayElement);
    List<TypePathEntry> twoLevels = Arrays.asList(arrayElement, arrayElement);

    AField param = firstParameter("m1(Ljava/lang/String;)V", stubFileLines);
    Assert.assertNotNull(
        "@Deprecated was not recorded on the parameter", param.lookup("Deprecated"));
    Assert.assertNull("@Nullable was recorded on the parameter", param.lookup("Nullable"));
    Assert.assertNotNull("@Nullable was not recorded on the type", param.type.lookup("Nullable"));
    Assert.assertNull("@Deprecated was recorded on the type", param.type.lookup("Deprecated"));

    param = firstParameter("m2([[Ljava/lang/String;)V", stubFileLines);
    Assert.assertNotNull(
        "@Deprecated was not recorded on the parameter", param.lookup("Deprecated"));
    Assert.assertNull("@Nullable was recorded on the parameter", param.lookup("Nullable"));
    Assert.assertNull("@Nullable was recorded on the array type", param.type.lookup("Nullable"));
    Assert.assertEquals(
        "wrong type paths",
        Arrays.asList(twoLevels),
        new ArrayList<>(param.type.innerTypes.keySet()));
    Assert.assertNotNull(
        "@Nullable was not recorded on the element type",
        param.type.innerTypes.get(twoLevels).lookup("Nullable"));

    param = firstParameter("m3([Ljava/lang/String;)V", stubFileLines);
    Assert.assertNotNull(
        "@Deprecated was not recorded on the parameter", param.lookup("Deprecated"));
    Assert.assertNull("@Nullable was recorded on the parameter", param.lookup("Nullable"));
    Assert.assertNull("@Nullable was recorded on the array type", param.type.lookup("Nullable"));
    Assert.assertEquals(
        "wrong type paths",
        Arrays.asList(oneLevel),
        new ArrayList<>(param.type.innerTypes.keySet()));
    Assert.assertNotNull(
        "@Nullable was not recorded on the component type",
        param.type.innerTypes.get(oneLevel).lookup("Nullable"));
  }

  /** The {@code @Target} of a nested annotation interface determines where it is recorded. */
  @Test
  public void testNestedAnnotationTargets() throws Exception {
    AField param =
        firstParameter(
            "m(Ljava/lang/String;)V",
            "package p;",
            "import org.checkerframework.framework.testchecker.defaulting.UpperBoundQual;",
            "class C {",
            "  void m(@UpperBoundQual.UbImplicit String s) {}",
            "}");
    Assert.assertNull(
        "@UpperBoundQual.UbImplicit was recorded on the parameter",
        param.lookup("UpperBoundQual.UbImplicit"));
    Assert.assertNotNull(
        "@UpperBoundQual.UbImplicit was not recorded on the type",
        param.type.lookup("UpperBoundQual.UbImplicit"));
  }

  /**
   * The {@code @Target} of an annotation interface that cannot be loaded is read from the
   * interface's definition in the input JAIF file.
   */
  @Test
  public void testTargetsFromAnnotationDefinitions() throws Exception {
    AScene scene = new AScene();
    Map<String, AnnotationDef> annotationDefs =
        IndexFileParser.parseString(
            String.join(
                System.lineSeparator(),
                "package q:",
                "annotation @TypeAnno: @java.lang.annotation.Target(value={TYPE_USE})",
                "annotation @DeclAnno: @java.lang.annotation.Target(value={FIELD})",
                ""),
            "testTargetsFromAnnotationDefinitions",
            scene);
    convert(
        scene,
        annotationDefs,
        "package p;",
        "import q.DeclAnno;",
        "import q.TypeAnno;",
        "class C {",
        "  @TypeAnno @DeclAnno String f;",
        "  @TypeAnno String[] g;",
        "}");
    AClass clazz = scene.classes.get("p.C");
    AField f = clazz.fields.get("f");
    Assert.assertNull("@TypeAnno was recorded on the field", f.lookup("TypeAnno"));
    Assert.assertNotNull("@TypeAnno was not recorded on the type", f.type.lookup("TypeAnno"));
    Assert.assertNotNull("@DeclAnno was not recorded on the field", f.lookup("DeclAnno"));
    Assert.assertNull("@DeclAnno was recorded on the type", f.type.lookup("DeclAnno"));
    AField g = clazz.fields.get("g");
    Assert.assertNull("@TypeAnno was recorded on the field", g.lookup("TypeAnno"));
    Assert.assertNotNull(
        "@TypeAnno was not recorded on the component type",
        g.type.innerTypes.get(element(Collections.emptyList())).lookup("TypeAnno"));
  }

  /**
   * Converts a stub file that declares a class {@code p.C} with a field {@code f}, using annotation
   * definitions from a JAIF file, and returns the field.
   *
   * @param jaifLines the lines of the JAIF file that holds the annotation definitions
   * @param stubFileLines the lines of the stub file
   * @return the scene element for field {@code f} of class {@code p.C}
   */
  private static AField fieldOfStubWithDefs(String[] jaifLines, String... stubFileLines)
      throws Exception {
    AScene scene = sceneOfStubWithDefs(jaifLines, stubFileLines);
    AField field = scene.classes.get("p.C").fields.get("f");
    Assert.assertNotNull("no scene element for field f", field);
    return field;
  }

  /**
   * Converts a stub file, using annotation definitions from a JAIF file, and returns the scene.
   *
   * @param jaifLines the lines of the JAIF file that holds the annotation definitions
   * @param stubFileLines the lines of the stub file
   * @return the scene that holds the contents of the stub file
   */
  private static AScene sceneOfStubWithDefs(String[] jaifLines, String... stubFileLines)
      throws Exception {
    AScene scene = new AScene();
    Map<String, AnnotationDef> annotationDefs =
        IndexFileParser.parseString(
            String.join(System.lineSeparator(), jaifLines) + System.lineSeparator(),
            "sceneOfStubWithDefs",
            scene);
    convert(scene, annotationDefs, stubFileLines);
    return scene;
  }

  /**
   * A single-type import of an annotation interface that the input JAIF file does not define
   * prevents the use of a definition, of another interface with the same simple name, that is keyed
   * by that simple name.
   */
  @Test
  public void testSingleTypeImportOfUndefinedAnnotation() throws Exception {
    AField f =
        fieldOfStubWithDefs(
            new String[] {
              "package q:", "annotation @Anno: @java.lang.annotation.Target(value={TYPE_USE})"
            },
            "package p;",
            "import r.Anno;",
            "class C {",
            "  @Anno String f;",
            "}");
    Assert.assertNotNull("@Anno was not recorded on the field", f.lookup("Anno"));
    Assert.assertNull("@Anno was recorded on the type", f.type.lookup("Anno"));
  }

  /**
   * A single-static-import, like a single-type import, prevents the use of a definition, of another
   * interface with the same simple name, that is keyed by that simple name.
   */
  @Test
  public void testSingleStaticImportOfUndefinedAnnotation() throws Exception {
    AField f =
        fieldOfStubWithDefs(
            new String[] {
              "package r:", "annotation @A: @java.lang.annotation.Target(value={TYPE_USE})"
            },
            "package p;",
            "import static q.Holder.A;",
            "class C {",
            "  @A String f;",
            "}");
    Assert.assertNotNull("@A was not recorded on the field", f.lookup("A"));
    Assert.assertNull("@A was recorded on the type", f.type.lookup("A"));
  }

  /**
   * A nested annotation interface that a static import makes available shadows a definition, of
   * another interface with the same simple name, that is keyed by that simple name.
   */
  @Test
  public void testStaticImportShadowsAnnotationDefinition() throws Exception {
    String holder = "org.checkerframework.framework.testchecker.defaulting.UpperBoundQual";
    String[] importDecls = {
      "import static " + holder + ".UbImplicit;", "import static " + holder + ".*;"
    };
    for (String importDecl : importDecls) {
      AField f =
          fieldOfStubWithDefs(
              new String[] {
                "package r:", "annotation @UbImplicit: @java.lang.annotation.Target(value={FIELD})"
              },
              "package p;",
              importDecl,
              "class C {",
              "  @UbImplicit String f;",
              "}");
      Assert.assertNull("@UbImplicit was recorded on the field", f.lookup("UbImplicit"));
      Assert.assertNotNull("@UbImplicit was not recorded on the type", f.type.lookup("UbImplicit"));
    }
  }

  /**
   * The {@code @Target} in the input JAIF file's definition of an annotation interface takes
   * precedence over the {@code @Target} of the interface's class.
   */
  @Test
  public void testAnnotationDefinitionTakesPrecedenceOverClass() throws Exception {
    // The class's @Target includes TYPE_USE but not FIELD.
    AField f =
        fieldOfStubWithDefs(
            new String[] {
              "package org.checkerframework.checker.nullness.qual:",
              "annotation @Nullable: @java.lang.annotation.Target(value={FIELD})"
            },
            "package p;",
            "import org.checkerframework.checker.nullness.qual.Nullable;",
            "class C {",
            "  @Nullable String f;",
            "}");
    Assert.assertNotNull("@Nullable was not recorded on the field", f.lookup("Nullable"));
    Assert.assertNull("@Nullable was recorded on the type", f.type.lookup("Nullable"));
  }

  /**
   * The first identifier of a qualified annotation name is not a subpackage of a package that is
   * imported on demand.
   */
  @Test
  public void testQualifiedNameBeforeWildcardImport() throws Exception {
    AField f =
        fieldOfStubWithDefs(
            new String[] {
              "package q:",
              "annotation @Anno: @java.lang.annotation.Target(value={TYPE_USE})",
              "package x.q:",
              "annotation @Anno: @java.lang.annotation.Target(value={FIELD})"
            },
            "package p;",
            "import x.*;",
            "class C {",
            "  @q.Anno String f;",
            "}");
    Assert.assertNull("@q.Anno was recorded on the field", f.lookup("q.Anno"));
    Assert.assertNotNull("@q.Anno was not recorded on the type", f.type.lookup("q.Anno"));
  }

  /**
   * Each step of name resolution considers the definitions in the input JAIF file: a single-type
   * import shadows a definition in the same package, which shadows a definition that is imported on
   * demand.
   */
  @Test
  public void testImportAndPackagePrecedence() throws Exception {
    AField f =
        fieldOfStubWithDefs(
            new String[] {
              "package p:",
              "annotation @A: @java.lang.annotation.Target(value={TYPE_USE})",
              "annotation @B: @java.lang.annotation.Target(value={TYPE_USE})",
              "package q:",
              "annotation @A: @java.lang.annotation.Target(value={FIELD})",
              "annotation @B: @java.lang.annotation.Target(value={FIELD})"
            },
            "package p;",
            "import q.*;",
            "import q.B;",
            "class C {",
            "  @A @B String f;",
            "}");
    Assert.assertNull("@A was recorded on the field", f.lookup("A"));
    Assert.assertNotNull("@A was not recorded on the type", f.type.lookup("A"));
    Assert.assertNotNull("@B was not recorded on the field", f.lookup("B"));
    Assert.assertNull("@B was recorded on the type", f.type.lookup("B"));
  }

  /**
   * An import on demand makes available a member annotation interface that the input JAIF file
   * defines, even if its enclosing type can be neither loaded nor found in the input JAIF file, as
   * a single-type import does.
   */
  @Test
  public void testImportOnDemandOfJaifMemberAnnotation() throws Exception {
    String[] importDecls = {"import q.*;", "import q.Outer;"};
    for (String importDecl : importDecls) {
      AField f =
          fieldOfStubWithDefs(
              new String[] {
                "package q:", "annotation @Outer$A: @java.lang.annotation.Target(value={TYPE_USE})"
              },
              "package p;",
              importDecl,
              "class C {",
              "  @Outer.A String f;",
              "}");
      Assert.assertNull(importDecl + ": @Outer.A was recorded on the field", f.lookup("Outer.A"));
      Assert.assertNotNull(
          importDecl + ": @Outer.A was not recorded on the type", f.type.lookup("Outer.A"));
    }
  }

  /**
   * A name in the current package can denote a member annotation interface that the input JAIF file
   * defines, even if its enclosing type can be neither loaded nor found in the input JAIF file.
   */
  @Test
  public void testSamePackageJaifMemberAnnotation() throws Exception {
    AField f =
        fieldOfStubWithDefs(
            new String[] {
              "package p:", "annotation @Outer$A: @java.lang.annotation.Target(value={TYPE_USE})"
            },
            "package p;",
            "class C {",
            "  @Outer.A String f;",
            "}");
    Assert.assertNull("@Outer.A was recorded on the field", f.lookup("Outer.A"));
    Assert.assertNotNull("@Outer.A was not recorded on the type", f.type.lookup("Outer.A"));
  }

  /**
   * An import on demand makes available a member annotation interface that the input JAIF file
   * defines as a member of a loadable class.
   */
  @Test
  public void testImportOnDemandOfJaifMemberOfLoadableClass() throws Exception {
    AField f =
        fieldOfStubWithDefs(
            new String[] {
              "package java.util:",
              "annotation @Map$A: @java.lang.annotation.Target(value={TYPE_USE})"
            },
            "package p;",
            "import java.util.*;",
            "class C {",
            "  @Map.A String f;",
            "}");
    Assert.assertNull("@Map.A was recorded on the field", f.lookup("Map.A"));
    Assert.assertNotNull("@Map.A was not recorded on the type", f.type.lookup("Map.A"));
  }

  /**
   * A static import makes available a member annotation interface that the input JAIF file defines,
   * even if its enclosing type can be neither loaded nor found in the input JAIF file.
   */
  @Test
  public void testStaticImportOfJaifMemberAnnotation() throws Exception {
    String[] importDecls = {"import static q.Outer.A;", "import static q.Outer.*;"};
    for (String importDecl : importDecls) {
      AField f =
          fieldOfStubWithDefs(
              new String[] {
                "package q:", "annotation @Outer$A: @java.lang.annotation.Target(value={TYPE_USE})"
              },
              "package p;",
              importDecl,
              "class C {",
              "  @A String f;",
              "}");
      Assert.assertNull(importDecl + ": @A was recorded on the field", f.lookup("A"));
      Assert.assertNotNull(importDecl + ": @A was not recorded on the type", f.type.lookup("A"));
    }
  }

  /**
   * A static import makes available a member annotation interface that the input JAIF file defines,
   * even if the stub file declares its enclosing type but omits the member.
   */
  @Test
  public void testStaticImportOfJaifMemberOfStubDeclaredType() throws Exception {
    String[] importDecls = {"import static q.Outer.A;", "import static q.Outer.*;"};
    for (String importDecl : importDecls) {
      AField f =
          fieldOfStubWithDefs(
              new String[] {
                "package q:", "annotation @Outer$A: @java.lang.annotation.Target(value={TYPE_USE})"
              },
              "package q;",
              "public class Outer {}",
              "package p;",
              importDecl,
              "class C {",
              "  @A String f;",
              "}");
      Assert.assertNull(importDecl + ": @A was recorded on the field", f.lookup("A"));
      Assert.assertNotNull(importDecl + ": @A was not recorded on the type", f.type.lookup("A"));
    }
  }

  /**
   * A qualified name {@code Outer.A} does not use the definition, in the input JAIF file, of a
   * top-level annotation interface {@code q.Outer$A} that the stub file declares, because it is not
   * a member of {@code q.Outer}. A name that denotes the top-level annotation interface does use
   * the definition, whichever name is converted first.
   */
  @Test
  public void testQualifiedNameDoesNotUseDefinitionOfTopLevelStubAnnotation() throws Exception {
    String memberField = "  @Outer.A String f;";
    String topLevelField = "  @Outer$A String g;";
    for (String[] fields :
        new String[][] {{memberField, topLevelField}, {topLevelField, memberField}}) {
      AScene scene =
          sceneOfStubWithDefs(
              new String[] {
                "package q:", "annotation @Outer$A: @java.lang.annotation.Target(value={TYPE_USE})"
              },
              "package q;",
              "class Outer {}",
              "@interface Outer$A {}",
              "class C {",
              fields[0],
              fields[1],
              "}");
      AClass c = scene.classes.get("q.C");
      AField f = c.fields.get("f");
      Assert.assertNotNull("@Outer.A was not recorded on the field", f.lookup("Outer.A"));
      Assert.assertNull("@Outer.A was recorded on the type", f.type.lookup("Outer.A"));
      AField g = c.fields.get("g");
      Assert.assertNull("@Outer$A was recorded on the field", g.lookup("Outer$A"));
      Assert.assertNotNull("@Outer$A was not recorded on the type", g.type.lookup("Outer$A"));
    }
  }

  /**
   * A static import does not use the definition, in the input JAIF file, of a top-level annotation
   * interface {@code q.Outer$A} that the stub file declares, because it is not a member of {@code
   * q.Outer}.
   */
  @Test
  public void testStaticImportDoesNotUseDefinitionOfTopLevelStubAnnotation() throws Exception {
    String[] importDecls = {"import static q.Outer.A;", "import static q.Outer.*;"};
    for (String importDecl : importDecls) {
      AField f =
          fieldOfStubWithDefs(
              new String[] {
                "package q:", "annotation @Outer$A: @java.lang.annotation.Target(value={TYPE_USE})"
              },
              "package q;",
              "public class Outer {}",
              "public @interface Outer$A {}",
              "package p;",
              importDecl,
              "class C {",
              "  @A String f;",
              "}");
      Assert.assertNotNull(importDecl + ": @A was not recorded on the field", f.lookup("A"));
      Assert.assertNull(importDecl + ": @A was recorded on the type", f.type.lookup("A"));
    }
  }

  /**
   * A qualified name {@code Outer.A} does not use the definition, in the input JAIF file, of a
   * top-level annotation interface {@code q.Outer$A} that the stub file declares, even if {@code
   * q.Outer} is not in the stub file or on the classpath, whether or not the input JAIF file
   * defines {@code q.Outer}. As a control, if the stub file does not declare {@code q.Outer$A},
   * then the name uses the definition.
   */
  @Test
  public void testQualifiedNameWithJaifOnlyOwnerDoesNotUseDefinitionOfTopLevelStubAnnotation()
      throws Exception {
    String typeUse = ": @java.lang.annotation.Target(value={TYPE_USE})";
    String[][] jaifs = {
      {"package q:", "annotation @Outer:", "annotation @Outer$A" + typeUse},
      {"package q:", "annotation @Outer$A" + typeUse}
    };
    // Each element is a package, an import, and a name.
    String[][] uses = {
      {"q", "", "Outer.A"},
      {"p", "import q.*;", "Outer.A"},
      {"p", "import q.Outer;", "Outer.A"},
      {"p", "", "q.Outer.A"}
    };
    for (String[] jaif : jaifs) {
      for (String[] use : uses) {
        for (boolean declared : new boolean[] {false, true}) {
          String anno = use[2];
          AScene scene =
              sceneOfStubWithDefs(
                  jaif,
                  "package q;",
                  declared ? "public @interface Outer$A {}" : "class Unrelated {}",
                  "package " + use[0] + ";",
                  use[1],
                  "class C {",
                  "  @" + anno + " String f;",
                  "}");
          AField f = scene.classes.get(use[0] + ".C").fields.get("f");
          String description =
              String.join(" ", jaif) + "; " + String.join(" ", use) + "; declared=" + declared;
          Assert.assertEquals(description, declared, f.lookup(anno) != null);
          Assert.assertEquals(description, !declared, f.type.lookup(anno) != null);
        }
      }
    }
  }

  /**
   * An annotation name that starts with an inherited member type denotes the same annotation
   * interface whether a static import or a qualified name supplies the member type. The stub class
   * {@code q.Sub} inherits {@code X} from {@code q.Base}, so {@code q.Sub.X.A} is {@code
   * q.Base.X.A}, not the {@code q.Sub$X$A} that the input JAIF file defines. As a control, if
   * {@code q.Base} declares no {@code X}, then the name denotes {@code q.Sub$X$A}.
   */
  @Test
  public void testStaticImportOfInheritedOwnerOfJaifMember() throws Exception {
    String[][] uses = {
      {"import static q.Sub.X;", "X.A"}, {"import static q.Sub.*;", "X.A"}, {"", "q.Sub.X.A"}
    };
    for (String[] use : uses) {
      for (boolean inherited : new boolean[] {false, true}) {
        String anno = use[1];
        AField f =
            fieldOfStubWithDefs(
                new String[] {
                  "package q:",
                  "annotation @Base$X$A: @java.lang.annotation.Target(value={FIELD})",
                  "annotation @Sub$X$A: @java.lang.annotation.Target(value={TYPE_USE})"
                },
                "package q;",
                "public class Base {",
                inherited ? "  public static class X { public @interface A {} }" : "",
                "}",
                "public class Sub extends Base {}",
                "package p;",
                use[0],
                "class C {",
                "  @" + anno + " String f;",
                "}");
        String description = String.join(" ", use) + "; inherited=" + inherited;
        Assert.assertEquals(description, inherited, f.lookup(anno) != null);
        Assert.assertEquals(description, !inherited, f.type.lookup(anno) != null);
      }
    }
  }

  /**
   * A static import makes available a member annotation interface that the input JAIF file defines
   * as a member of a loadable class.
   */
  @Test
  public void testStaticImportOfJaifMemberOfLoadableClass() throws Exception {
    String[] importDecls = {"import static java.util.Map.A;", "import static java.util.Map.*;"};
    for (String importDecl : importDecls) {
      AField f =
          fieldOfStubWithDefs(
              new String[] {
                "package java.util:",
                "annotation @Map$A: @java.lang.annotation.Target(value={TYPE_USE})"
              },
              "package p;",
              importDecl,
              "class C {",
              "  @A String f;",
              "}");
      Assert.assertNull(importDecl + ": @A was recorded on the field", f.lookup("A"));
      Assert.assertNotNull(importDecl + ": @A was not recorded on the type", f.type.lookup("A"));
    }
  }

  /**
   * A member annotation interface that the input JAIF file defines as a member of a stub-file type
   * hides a member type of the same name that the stub-file type inherits.
   */
  @Test
  public void testStaticImportOfJaifMemberHidesInheritedStubMember() throws Exception {
    String[] importDecls = {"import static q.Sub.A;", "import static q.Sub.*;"};
    for (String importDecl : importDecls) {
      AField f =
          fieldOfStubWithDefs(
              new String[] {
                "package q:", "annotation @Sub$A: @java.lang.annotation.Target(value={TYPE_USE})"
              },
              "package q;",
              "public class Base {",
              "  public static class A {}",
              "}",
              "public class Sub extends Base {}",
              "package p;",
              importDecl,
              "class C {",
              "  @A String f;",
              "}");
      Assert.assertNull(importDecl + ": @A was recorded on the field", f.lookup("A"));
      Assert.assertNotNull(importDecl + ": @A was not recorded on the type", f.type.lookup("A"));
    }
  }

  /**
   * A member annotation interface that the input JAIF file defines as a member of a loadable class
   * hides a member type of the same name that the class inherits.
   */
  @Test
  public void testStaticImportOfJaifMemberHidesInheritedClassMember() throws Exception {
    String[] importDecls = {
      "import static java.util.HashMap.SimpleEntry;", "import static java.util.HashMap.*;"
    };
    for (String importDecl : importDecls) {
      AField f =
          fieldOfStubWithDefs(
              new String[] {
                "package java.util:",
                "annotation @HashMap$SimpleEntry: @java.lang.annotation.Target(value={TYPE_USE})"
              },
              "package p;",
              importDecl,
              "class C {",
              "  @SimpleEntry String f;",
              "}");
      Assert.assertNull(
          importDecl + ": @SimpleEntry was recorded on the field", f.lookup("SimpleEntry"));
      Assert.assertNotNull(
          importDecl + ": @SimpleEntry was not recorded on the type", f.type.lookup("SimpleEntry"));
    }
  }

  /**
   * A member annotation interface that the input JAIF file defines as a member of a type hides a
   * member type of the same name that the type inherits, even when a qualified name names it.
   */
  @Test
  public void testQualifiedJaifMemberHidesInheritedMember() throws Exception {
    AField f =
        fieldOfStubWithDefs(
            new String[] {
              "package q:", "annotation @Sub$A: @java.lang.annotation.Target(value={TYPE_USE})"
            },
            "package q;",
            "public class Base {",
            "  public static class A {}",
            "}",
            "public class Sub extends Base {}",
            "package p;",
            "class C {",
            "  @q.Sub.A String f;",
            "}");
    Assert.assertNull("@q.Sub.A was recorded on the field", f.lookup("q.Sub.A"));
    Assert.assertNotNull("@q.Sub.A was not recorded on the type", f.type.lookup("q.Sub.A"));

    AField g =
        fieldOfStubWithDefs(
            new String[] {
              "package java.util:",
              "annotation @HashMap$SimpleEntry: @java.lang.annotation.Target(value={TYPE_USE})"
            },
            "package p;",
            "class C {",
            "  @java.util.HashMap.SimpleEntry String f;",
            "}");
    Assert.assertNull(
        "@java.util.HashMap.SimpleEntry was recorded on the field",
        g.lookup("java.util.HashMap.SimpleEntry"));
    Assert.assertNotNull(
        "@java.util.HashMap.SimpleEntry was not recorded on the type",
        g.type.lookup("java.util.HashMap.SimpleEntry"));
  }

  /**
   * A static import makes available a member annotation interface that the input JAIF file defines
   * as a member of a supertype of the imported type, if no type along the way declares a member
   * type of the same name.
   */
  @Test
  public void testStaticImportOfInheritedJaifMember() throws Exception {
    String[] importDecls = {"import static q.Sub.A;", "import static q.Sub.*;"};
    for (String importDecl : importDecls) {
      AField f =
          fieldOfStubWithDefs(
              new String[] {
                "package q:", "annotation @Base$A: @java.lang.annotation.Target(value={TYPE_USE})"
              },
              "package q;",
              "public class Base {}",
              "public class Sub extends Base {}",
              "package p;",
              importDecl,
              "class C {",
              "  @A String f;",
              "}");
      Assert.assertNull(importDecl + ": @A was recorded on the field", f.lookup("A"));
      Assert.assertNotNull(importDecl + ": @A was not recorded on the type", f.type.lookup("A"));
    }
    importDecls =
        new String[] {
          "import static java.util.HashMap.Anno;", "import static java.util.HashMap.*;"
        };
    for (String importDecl : importDecls) {
      AField f =
          fieldOfStubWithDefs(
              new String[] {
                "package java.util:",
                "annotation @AbstractMap$Anno: @java.lang.annotation.Target(value={TYPE_USE})"
              },
              "package p;",
              importDecl,
              "class C {",
              "  @Anno String f;",
              "}");
      Assert.assertNull(importDecl + ": @Anno was recorded on the field", f.lookup("Anno"));
      Assert.assertNotNull(
          importDecl + ": @Anno was not recorded on the type", f.type.lookup("Anno"));
    }
  }

  /**
   * The {@code @Target} of an annotation interface is not read from a definition, in the input JAIF
   * file, of another annotation interface that has the same simple name. A converter that the
   * public constructor creates resolves {@code A} to the annotation interface {@code A} of the
   * unnamed package, whose binary name {@code A} is the simple name of {@code q.A}.
   */
  @Test
  public void testTargetsNotFromDefinitionWithSameSimpleName() throws Exception {
    AScene scene = new AScene();
    Map<String, AnnotationDef> annotationDefs =
        IndexFileParser.parseString(
            String.join(
                System.lineSeparator(),
                "package q:",
                "annotation @A: @java.lang.annotation.Target(value={TYPE_USE})",
                ""),
            "testTargetsNotFromDefinitionWithSameSimpleName",
            scene);
    ToIndexFileConverter cuConverter =
        new ToIndexFileConverter(null, Collections.emptyList(), scene, annotationDefs);
    CompilationUnit cu =
        StaticJavaParser.parse(
            String.join(
                System.lineSeparator(), "@interface A {}", "class C {", "  @A String f;", "}"));
    cu.getType(1).accept(cuConverter, scene.classes.getVivify("C"));
    AField f = scene.classes.get("C").fields.get("f");
    Assert.assertNotNull("@A was not recorded on the field", f.lookup("A"));
    Assert.assertNull("@A was recorded on the type", f.type.lookup("A"));
  }

  /**
   * A definition, in the input JAIF file, of an annotation interface in the unnamed package keeps
   * its simple name as its key when a later definition has the same simple name, so the converter
   * reads its {@code @Target}.
   */
  @Test
  public void testUnnamedPackageDefinitionBeforeDefinitionWithSameSimpleName() throws Exception {
    AScene scene = new AScene();
    Map<String, AnnotationDef> annotationDefs =
        IndexFileParser.parseString(
            String.join(
                System.lineSeparator(),
                "package:",
                "annotation @A: @java.lang.annotation.Target(value={TYPE_USE})",
                "package q:",
                "annotation @A: @java.lang.annotation.Target(value={FIELD})",
                ""),
            "testUnnamedPackageDefinitionBeforeDefinitionWithSameSimpleName",
            scene);
    Assert.assertNotNull("the definition of A was removed", annotationDefs.get("A"));
    Assert.assertEquals("A", annotationDefs.get("A").name);
    // `extractScene` skips a compilation unit in the unnamed package, so visit the class directly.
    ToIndexFileConverter cuConverter =
        new ToIndexFileConverter(null, Collections.emptyList(), scene, annotationDefs);
    CompilationUnit cu =
        StaticJavaParser.parse(
            String.join(System.lineSeparator(), "class C {", "  @A String f;", "}"));
    cu.getType(0).accept(cuConverter, scene.classes.getVivify("C"));
    AField f = scene.classes.get("C").fields.get("f");
    Assert.assertNull("@A was recorded on the field", f.lookup("A"));
    Assert.assertNotNull("@A was not recorded on the type", f.type.lookup("A"));
  }

  /**
   * A single-type import of an annotation interface whose class file is too new for this JVM uses
   * the input JAIF file's definition of that interface, but not a definition of another interface
   * with the same simple name.
   */
  @Test
  public void testSingleTypeImportOfUnreadableJaifAnnotation() throws Exception {
    String pkg = "org.checkerframework.framework.stub.unreadablejaifimport";
    Path packageDir = testClassesDirectory(pkg);
    try {
      writeClassFiles(packageDir, pkg, "@interface A {} @interface B {}", "A", "B");
      makeClassFileVersionUnsupported(packageDir.resolve("A.class"));
      makeClassFileVersionUnsupported(packageDir.resolve("B.class"));
      AField f =
          fieldOfStubWithDefs(
              new String[] {
                "package " + pkg + ":",
                "annotation @A: @java.lang.annotation.Target(value={TYPE_USE})",
                "package r:",
                "annotation @B: @java.lang.annotation.Target(value={TYPE_USE})"
              },
              "package p;",
              "import " + pkg + ".A;",
              "import " + pkg + ".B;",
              "class C {",
              "  @A @B String f;",
              "}");
      Assert.assertNull("@A was recorded on the field", f.lookup("A"));
      Assert.assertNotNull("@A was not recorded on the type", f.type.lookup("A"));
      Assert.assertNotNull("@B was not recorded on the field", f.lookup("B"));
      Assert.assertNull("@B was recorded on the type", f.type.lookup("B"));
    } finally {
      deleteRecursively(packageDir);
    }
  }

  /**
   * A name that a single-type import binds because it is the imported name itself, already
   * qualified, uses the input JAIF file's definition of the imported annotation interface, whose
   * class file is too new for this JVM, just as the simple name does.
   */
  @Test
  public void testQualifiedNameOfSingleTypeImportOfUnreadableJaifAnnotation() throws Exception {
    String pkg = "org.checkerframework.framework.stub.unreadablejaifqualifiedimport";
    Path packageDir = testClassesDirectory(pkg);
    try {
      writeClassFiles(packageDir, pkg, "@interface A {}", "A");
      makeClassFileVersionUnsupported(packageDir.resolve("A.class"));
      AField f =
          fieldOfStubWithDefs(
              new String[] {
                "package " + pkg + ":",
                "annotation @A: @java.lang.annotation.Target(value={TYPE_USE})"
              },
              "package p;",
              "import " + pkg + ".A;",
              "class C {",
              "  @A @" + pkg + ".A String f;",
              "}");
      Assert.assertNull("@A was recorded on the field", f.lookup("A"));
      Assert.assertNotNull("@A was not recorded on the type", f.type.lookup("A"));
      Assert.assertNull("@" + pkg + ".A was recorded on the field", f.lookup(pkg + ".A"));
      Assert.assertNotNull(
          "@" + pkg + ".A was not recorded on the type", f.type.lookup(pkg + ".A"));
    } finally {
      deleteRecursively(packageDir);
    }
  }

  /**
   * An annotation interface of the current package, or of a package that an import on demand
   * imports from, whose class file is too new for this JVM, takes its {@code @Target} from its
   * definition in the input JAIF file.
   */
  @Test
  public void testUnreadableJaifAnnotationInPackageOrOnDemandImport() throws Exception {
    String pkg = "org.checkerframework.framework.stub.unreadablejaifpackage";
    Path packageDir = testClassesDirectory(pkg);
    try {
      writeClassFiles(packageDir, pkg, "@interface A {}", "A");
      makeClassFileVersionUnsupported(packageDir.resolve("A.class"));
      String[] jaifLines = {
        "package " + pkg + ":", "annotation @A: @java.lang.annotation.Target(value={TYPE_USE})", ""
      };

      AScene scene = new AScene();
      Map<String, AnnotationDef> annotationDefs =
          IndexFileParser.parseString(
              String.join(System.lineSeparator(), jaifLines),
              "testUnreadableJaifAnnotationInPackageOrOnDemandImport",
              scene);
      convert(scene, annotationDefs, "package " + pkg + ";", "class C {", "  @A String f;", "}");
      AField f = scene.classes.get(pkg + ".C").fields.get("f");
      Assert.assertNull("same package: @A was recorded on the field", f.lookup("A"));
      Assert.assertNotNull("same package: @A was not recorded on the type", f.type.lookup("A"));

      f =
          fieldOfStubWithDefs(
              jaifLines, "package p;", "import " + pkg + ".*;", "class C {", "  @A String f;", "}");
      Assert.assertNull("import on demand: @A was recorded on the field", f.lookup("A"));
      Assert.assertNotNull("import on demand: @A was not recorded on the type", f.type.lookup("A"));
    } finally {
      deleteRecursively(packageDir);
    }
  }

  /**
   * A simple name that no type in scope, no import, and no type of the current package has does not
   * denote an annotation interface of another package that the input JAIF file defines, even if
   * that is the only definition with that simple name.
   */
  @Test
  public void testUnresolvedSimpleNameDoesNotUseDefinitionInOtherPackage() throws Exception {
    AField f =
        fieldOfStubWithDefs(
            new String[] {
              "package q:", "annotation @A: @java.lang.annotation.Target(value={TYPE_USE})"
            },
            "package p;",
            "class C {",
            "  @A String f;",
            "}");
    Assert.assertNotNull("@A was not recorded on the field", f.lookup("A"));
    Assert.assertNull("@A was recorded on the type", f.type.lookup("A"));
  }

  /**
   * A static import from a type that is not on the classpath does not make available a top-level
   * class, whose name contains {@code $}, that has the binary name of a member type of that type,
   * even if the input JAIF file defines an annotation interface with that binary name.
   */
  @Test
  public void testStaticImportFromAbsentOwnerIgnoresTopLevelDollarClass() throws Exception {
    String pkg = "org.checkerframework.framework.stub.absentownerdollar";
    Path packageDir = testClassesDirectory(pkg);
    try {
      writeClassFiles(packageDir, pkg, "@interface Outer$String {}", "Outer$String");
      AScene scene = new AScene();
      Map<String, AnnotationDef> annotationDefs =
          IndexFileParser.parseString(
              String.join(
                  System.lineSeparator(),
                  "package " + pkg + ":",
                  "annotation @Outer$String: @java.lang.annotation.Target(value={TYPE_USE})",
                  ""),
              "testStaticImportFromAbsentOwnerIgnoresTopLevelDollarClass",
              scene);
      String jaif =
          convert(
              scene,
              annotationDefs,
              "package p;",
              "import static " + pkg + ".Outer.*;",
              "class C {",
              "  void m(String s) {}",
              "}");
      assertMethod(jaif, "C", "m(Ljava/lang/String;)V");
    } finally {
      deleteRecursively(packageDir);
    }
  }

  /**
   * A method's JVML descriptor uses the binary name of a member type that a static import makes
   * available.
   */
  @Test
  public void testStaticImportOfMemberType() throws Exception {
    String[] importDecls = {"import static java.util.Map.Entry;", "import static java.util.Map.*;"};
    for (String importDecl : importDecls) {
      String jaif =
          convert(
              "package p;", importDecl, "class C {", "  void m(Entry<String, String> e) {}", "}");
      assertMethod(jaif, "C", "m(Ljava/util/Map$Entry;)V");
    }
  }

  /** A static import makes available a static member type that the imported type inherits. */
  @Test
  public void testStaticImportOfInheritedMemberType() throws Exception {
    String[] importDecls = {
      "import static java.util.HashMap.SimpleEntry;", "import static java.util.HashMap.*;"
    };
    for (String importDecl : importDecls) {
      String jaif =
          convert(
              "package p;",
              importDecl,
              "class C {",
              "  void m(SimpleEntry<String, String> e) {}",
              "}");
      assertMethod(jaif, "C", "m(Ljava/util/AbstractMap$SimpleEntry;)V");
    }
  }

  /**
   * A static-import-on-demand does not make available an instance member type, but a
   * type-import-on-demand does.
   */
  @Test
  public void testStaticImportOnDemandOmitsInstanceMemberType() throws Exception {
    String jaif =
        convert(
            "package p;",
            "import static p.Outer.*;",
            "class Outer {",
            "  public class String {}",
            "}",
            "class C {",
            "  void m(String s) {}",
            "}");
    assertMethod(jaif, "C", "m(Ljava/lang/String;)V");
    jaif =
        convert(
            "package p;",
            "import p.Outer.*;",
            "class Outer {",
            "  public class String {}",
            "}",
            "class C {",
            "  void m(String s) {}",
            "}");
    assertMethod(jaif, "C", "m(Lp/Outer$String;)V");
  }

  /**
   * A static import makes available a member type whose stub declaration omits {@code static} but
   * whose classpath counterpart is static, whether the imported type declares or inherits it.
   */
  @Test
  public void testStaticImportOfMemberTypeWithOmittedStatic() throws Exception {
    for (String owner : new String[] {"AbstractMap", "HashMap"}) {
      for (String imported : new String[] {"SimpleEntry", "*"}) {
        String jaif =
            convert(
                "package q;",
                "import static java.util." + owner + "." + imported + ";",
                "class C {",
                "  void m(SimpleEntry x) {}",
                "}",
                "package java.util;",
                "class AbstractMap {",
                "  class SimpleEntry {}",
                "}");
        assertMethod(jaif, "C", "m(Ljava/util/AbstractMap$SimpleEntry;)V");
      }
    }
  }

  /** A single-static-import of a field does not shadow a type of the same name. */
  @Test
  public void testStaticImportOfFieldDoesNotShadowType() throws Exception {
    String jaif =
        convert(
            "package p;",
            "import static p.Constants.String;",
            "class Constants {",
            "  public static int String;",
            "}",
            "class C {",
            "  void m(String s) {}",
            "}");
    assertMethod(jaif, "C", "m(Ljava/lang/String;)V");
  }

  /** A static import makes a nested annotation interface available by its simple name. */
  @Test
  public void testStaticImportOfNestedAnnotation() throws Exception {
    String holder = "org.checkerframework.framework.testchecker.defaulting.UpperBoundQual";
    String[] importDecls = {
      "import static " + holder + ".UbImplicit;", "import static " + holder + ".*;"
    };
    for (String importDecl : importDecls) {
      AField param =
          firstParameter(
              "m(Ljava/lang/String;)V",
              "package p;",
              importDecl,
              "class C {",
              "  void m(@UbImplicit String s) {}",
              "}");
      Assert.assertNull("@UbImplicit was recorded on the parameter", param.lookup("UbImplicit"));
      Assert.assertNotNull(
          "@UbImplicit was not recorded on the type", param.type.lookup("UbImplicit"));
    }
  }

  /**
   * An annotation interface that an enclosing declaration of the stub file declares shadows an
   * imported one of the same name when its {@code @Target} is determined.
   */
  @Test
  public void testNestedAnnotationShadowsImport() throws Exception {
    // p.C$Nullable cannot be loaded, so its @Target is unknown and it is a declaration annotation.
    AField param =
        firstParameter(
            "m(Ljava/lang/String;)V",
            "package p;",
            "import org.checkerframework.checker.nullness.qual.Nullable;",
            "class C {",
            "  @interface Nullable {}",
            "  void m(@Nullable String s) {}",
            "}");
    Assert.assertNotNull("@Nullable was not recorded on the parameter", param.lookup("Nullable"));
    Assert.assertNull("@Nullable was recorded on the type", param.type.lookup("Nullable"));

    // UpperBoundQual.UbImplicit is on the classpath, and its @Target is TYPE_USE.
    AMethod method =
        sceneOfStub(
                "package org.checkerframework.framework.testchecker.defaulting;",
                "class UpperBoundQual {",
                "  @interface UbImplicit {}",
                "  void m(@UbImplicit String s) {}",
                "}")
            .classes
            .get("org.checkerframework.framework.testchecker.defaulting.UpperBoundQual")
            .methods
            .get("m(Ljava/lang/String;)V");
    param = method.parameters.get(0);
    Assert.assertNull("@UbImplicit was recorded on the parameter", param.lookup("UbImplicit"));
    Assert.assertNotNull(
        "@UbImplicit was not recorded on the type", param.type.lookup("UbImplicit"));
  }

  /**
   * An annotation name that denotes a nested annotation interface in one class and an imported one
   * elsewhere gets the {@code @Target} of the interface that it denotes at each use.
   */
  @Test
  public void testShadowingAnnotationTargetsAreNotShared() throws Exception {
    AScene scene =
        sceneOfStub(
            "package p;",
            "import org.checkerframework.checker.nullness.qual.Nullable;",
            "class A {",
            "  void m(@Nullable String s) {}",
            "}",
            "class B {",
            "  @interface Nullable {}",
            "  void m(@Nullable String s) {}",
            "}",
            "class C {",
            "  void m(@Nullable String s) {}",
            "}");
    // The imported @Nullable is TYPE_USE.  p.B$Nullable cannot be loaded, so its @Target is
    // unknown and it is a declaration annotation.
    for (String className : new String[] {"p.A", "p.B", "p.C"}) {
      AField param =
          scene.classes.get(className).methods.get("m(Ljava/lang/String;)V").parameters.get(0);
      boolean isTypeUse = !className.equals("p.B");
      Assert.assertEquals(
          "@Nullable on the parameter in " + className,
          !isTypeUse,
          param.lookup("Nullable") != null);
      Assert.assertEquals(
          "@Nullable on the type in " + className,
          isTypeUse,
          param.type.lookup("Nullable") != null);
    }
  }

  /**
   * An annotation that precedes a field's type or a method's return type is recorded as a
   * declaration annotation or as a type annotation, according to its {@code @Target}. As a type
   * annotation, it applies to the innermost component type of an array type.
   */
  @Test
  public void testFieldAndReturnTypeAnnotationTargets() throws Exception {
    String[] stubFileLines = {
      "package p;",
      "import org.checkerframework.checker.nullness.qual.Nullable;",
      "class C {",
      "  @Nullable @Deprecated String f;",
      "  @Nullable @Deprecated String[] m();",
      "}"
    };
    AField field = fieldOfStub(stubFileLines);
    Assert.assertNotNull("@Deprecated was not recorded on the field", field.lookup("Deprecated"));
    Assert.assertNull("@Nullable was recorded on the field", field.lookup("Nullable"));
    Assert.assertNotNull("@Nullable was not recorded on the type", field.type.lookup("Nullable"));
    Assert.assertNull("@Deprecated was recorded on the type", field.type.lookup("Deprecated"));

    AMethod method = methodOfStub("m()[Ljava/lang/String;", stubFileLines);
    Assert.assertNotNull("@Deprecated was not recorded on the method", method.lookup("Deprecated"));
    Assert.assertNull("@Nullable was recorded on the method", method.lookup("Nullable"));
    Assert.assertNull(
        "@Nullable was recorded on the array type", method.returnType.lookup("Nullable"));
    ATypeElement componentType = method.returnType.innerTypes.get(element(Collections.emptyList()));
    Assert.assertNotNull("no scene element for the component type", componentType);
    Assert.assertNotNull(
        "@Nullable was not recorded on the component type", componentType.lookup("Nullable"));
  }

  /**
   * An annotation on a {@code void} method is recorded only as a declaration annotation, even if
   * its {@code @Target} includes {@code TYPE_USE}.
   */
  @Test
  public void testVoidMethodAnnotationTargets() throws Exception {
    String[] stubFileLines = {
      "package p;",
      "import org.checkerframework.checker.mustcall.qual.MustCallAlias;",
      "import org.checkerframework.checker.nullness.qual.Nullable;",
      "class C {",
      "  @MustCallAlias void m1();",
      "  @Nullable void m2();",
      "}"
    };
    AMethod method = methodOfStub("m1()V", stubFileLines);
    Assert.assertNotNull(
        "@MustCallAlias was not recorded on the method", method.lookup("MustCallAlias"));
    Assert.assertTrue(
        "an annotation was recorded on the void return type",
        method.returnType.tlAnnotationsHere.isEmpty());

    method = methodOfStub("m2()V", stubFileLines);
    Assert.assertNotNull("@Nullable was not recorded on the method", method.lookup("Nullable"));
    Assert.assertTrue(
        "an annotation was recorded on the void return type",
        method.returnType.tlAnnotationsHere.isEmpty());
  }

  /**
   * An annotation that precedes a constructor declaration is recorded as a declaration annotation
   * or as an annotation on the type of the constructed object, according to its {@code @Target}.
   */
  @Test
  public void testConstructorAnnotationTargets() throws Exception {
    AMethod constructor =
        methodOfStub(
            "<init>()V",
            "package p;",
            "import org.checkerframework.checker.mustcall.qual.MustCallAlias;",
            "import org.checkerframework.checker.nullness.qual.Nullable;",
            "class C {",
            "  @Nullable @Deprecated @MustCallAlias C() {}",
            "}");
    Assert.assertNull("@Nullable was recorded on the constructor", constructor.lookup("Nullable"));
    Assert.assertNotNull(
        "@Nullable was not recorded on the constructed type",
        constructor.returnType.lookup("Nullable"));
    Assert.assertNotNull(
        "@Deprecated was not recorded on the constructor", constructor.lookup("Deprecated"));
    Assert.assertNull(
        "@Deprecated was recorded on the constructed type",
        constructor.returnType.lookup("Deprecated"));
    Assert.assertNotNull(
        "@MustCallAlias was not recorded on the constructor", constructor.lookup("MustCallAlias"));
    Assert.assertNotNull(
        "@MustCallAlias was not recorded on the constructed type",
        constructor.returnType.lookup("MustCallAlias"));
  }

  /**
   * A method's or constructor's type parameters are not in scope in its modifiers, so an annotation
   * among the modifiers denotes an imported annotation interface, even if a type parameter has the
   * same name.
   */
  @Test
  public void testTypeParameterNotInScopeInModifiers() throws Exception {
    String[] stubFileLines = {
      "package p;",
      "import org.checkerframework.checker.nullness.qual.Nullable;",
      "class C {",
      "  @Nullable <Nullable> String m();",
      "  @Nullable <Nullable> C() {}",
      "}"
    };
    AMethod method = methodOfStub("m()Ljava/lang/String;", stubFileLines);
    Assert.assertNull("@Nullable was recorded on the method", method.lookup("Nullable"));
    Assert.assertNotNull(
        "@Nullable was not recorded on the return type", method.returnType.lookup("Nullable"));

    AMethod constructor = methodOfStub("<init>()V", stubFileLines);
    Assert.assertNull("@Nullable was recorded on the constructor", constructor.lookup("Nullable"));
    Assert.assertNotNull(
        "@Nullable was not recorded on the constructed type",
        constructor.returnType.lookup("Nullable"));
  }

  /**
   * An annotation whose {@code @Target} permits neither the declaration nor {@code TYPE_USE} is
   * recorded as a declaration annotation.
   */
  @Test
  public void testAnnotationNotPermittedByTarget() throws Exception {
    String[] stubFileLines = {
      "package p;", "class C {", "  @Override String f;", "  void m(@Override String s) {}", "}"
    };
    AField field = fieldOfStub(stubFileLines);
    Assert.assertNotNull("@Override was not recorded on the field", field.lookup("Override"));
    AField param = firstParameter("m(Ljava/lang/String;)V", stubFileLines);
    Assert.assertNotNull("@Override was not recorded on the parameter", param.lookup("Override"));
  }

  /**
   * The annotations of a field whose brackets follow its name are recorded at the type paths of
   * that field's own type, which can differ from the type of another field in the same declaration.
   */
  @Test
  public void testBracketsAfterFieldName() throws Exception {
    AClass clazz =
        classOfStub(
            "package p;",
            "import java.util.List;",
            "import org.checkerframework.checker.nullness.qual.Nullable;",
            "class C {",
            "  @Nullable List<@B String> g, f[];",
            "}");
    AField g = clazz.fields.get("g");
    Assert.assertNotNull("@Nullable was not recorded on the type of g", g.type.lookup("Nullable"));
    Assert.assertEquals(
        "wrong type paths for g",
        Arrays.asList(outerTypeArgument),
        new ArrayList<>(g.type.innerTypes.keySet()));
    Assert.assertNotNull(
        "@B was not recorded on the type argument of g",
        g.type.innerTypes.get(outerTypeArgument).lookup("B"));

    AField f = clazz.fields.get("f");
    List<TypePathEntry> elementTypePath = element(Collections.emptyList());
    List<TypePathEntry> typeArgumentPath = new ArrayList<>(elementTypePath);
    typeArgumentPath.add(firstTypeArgument);
    Assert.assertNull("@Nullable was recorded on the array type", f.type.lookup("Nullable"));
    Assert.assertEquals(
        "wrong type paths for f", Arrays.asList(typeArgumentPath, elementTypePath), typePaths(f));
    Assert.assertNotNull(
        "@Nullable was not recorded on the component type",
        f.type.innerTypes.get(elementTypePath).lookup("Nullable"));
    Assert.assertNotNull(
        "@B was not recorded on the type argument of the component type",
        f.type.innerTypes.get(typeArgumentPath).lookup("B"));
  }

  /**
   * A qualified annotation name that ends with a single-type import's name does not cause a crash.
   */
  @Test
  public void testQualifiedNameEndingWithImport() throws Exception {
    AField param =
        firstParameter(
            "m(Ljava/lang/String;)V",
            "package p;",
            "import x.y.Nullable;",
            "class C {",
            "  void m(@a.b.x.y.Nullable String s) {}",
            "}");
    Assert.assertNotNull(
        "@a.b.x.y.Nullable was not recorded on the parameter", param.lookup("a.b.x.y.Nullable"));
  }

  /**
   * Tests that an annotation on a nested type argument is recorded even when no annotation appears
   * on the type argument that encloses it.
   */
  @Test
  public void testNestedTypeArgumentWithoutEnclosingAnnotation() throws Exception {
    AField field =
        fieldOfStub(
            "package p;",
            "import java.util.List;",
            "class C {",
            "  List<List<@Nullable String>> f;",
            "}");
    ATypeElement inner = field.type.innerTypes.get(innerTypeArgument);
    Assert.assertNotNull("no entry for the nested type argument", inner);
    Assert.assertNotNull(
        "@Nullable was not recorded on the nested type argument", inner.lookup("Nullable"));
  }

  /** Tests that annotations at several levels of nesting are each recorded at their own level. */
  @Test
  public void testAnnotationsAtEveryLevel() throws Exception {
    AField field =
        fieldOfStub(
            "package p;",
            "import java.util.List;",
            "class C {",
            "  List<@A List<@B String>> f;",
            "}");
    ATypeElement outer = field.type.innerTypes.get(outerTypeArgument);
    Assert.assertNotNull("no entry for the outer type argument", outer);
    Assert.assertNotNull("@A was not recorded on the outer type argument", outer.lookup("A"));
    Assert.assertNull("@B was recorded on the outer type argument", outer.lookup("B"));
    ATypeElement inner = field.type.innerTypes.get(innerTypeArgument);
    Assert.assertNotNull("no entry for the nested type argument", inner);
    Assert.assertNotNull("@B was not recorded on the nested type argument", inner.lookup("B"));
    Assert.assertNull("@A was recorded on the nested type argument", inner.lookup("A"));
  }

  /** Tests that an annotation on the bound of a wildcard type argument is recorded. */
  @Test
  public void testWildcardBound() throws Exception {
    AField field =
        fieldOfStub(
            "package p;",
            "import java.util.List;",
            "class C {",
            "  List<? extends @A String> f;",
            "}");
    Assert.assertEquals("wrong type paths", Arrays.asList(bound()), typePaths(field));
    ATypeElement inner = field.type.innerTypes.get(bound());
    Assert.assertNotNull("@A was not recorded on the wildcard bound", inner.lookup("A"));
  }

  /**
   * Tests that the annotations of an array type that is a type argument are recorded, each at the
   * array level to which it applies.
   */
  @Test
  public void testArrayTypeArgument() throws Exception {
    AField field =
        fieldOfStub(
            "package p;", "import java.util.List;", "class C {", "  List<@A String @B []> f;", "}");
    Assert.assertEquals(
        "wrong type paths",
        Arrays.asList(outerTypeArgument, element(outerTypeArgument)),
        typePaths(field));
    // `@B` applies to `String[]`, the type argument itself.
    ATypeElement arrayType = field.type.innerTypes.get(outerTypeArgument);
    Assert.assertNotNull("@B was not recorded on the array type", arrayType.lookup("B"));
    Assert.assertNull("@A was recorded on the array type", arrayType.lookup("A"));
    // `@A` applies to `String`, the component type.
    ATypeElement componentType = field.type.innerTypes.get(element(outerTypeArgument));
    Assert.assertNotNull("@A was not recorded on the component type", componentType.lookup("A"));
    Assert.assertNull("@B was recorded on the component type", componentType.lookup("B"));
  }

  /**
   * Tests that an annotation on an inner array level of a type argument is recorded at that level
   * rather than at a deeper one.
   */
  @Test
  public void testNestedArrayTypeArgument() throws Exception {
    AField field =
        fieldOfStub(
            "package p;", "import java.util.List;", "class C {", "  List<String[] @A []> f;", "}");
    // `@A` applies to `String[]`, which is the component type of the type argument `String[][]`.
    Assert.assertEquals(
        "wrong type paths", Arrays.asList(element(outerTypeArgument)), typePaths(field));
    ATypeElement componentType = field.type.innerTypes.get(element(outerTypeArgument));
    Assert.assertNotNull("@A was not recorded on the component type", componentType.lookup("A"));
  }

  /**
   * Tests that the annotations of a field whose type is an array type are recorded, each at the
   * array level to which it applies.
   */
  @Test
  public void testArrayFieldType() throws Exception {
    AField field = fieldOfStub("package p;", "class C {", "  String @A [] @B [] f;", "}");
    // `@A` applies to `String[][]`, the type of the field itself.
    Assert.assertNotNull("@A was not recorded on the field's type", field.type.lookup("A"));
    Assert.assertNull("@B was recorded on the field's type", field.type.lookup("B"));
    // `@B` applies to `String[]`, the component type.
    Assert.assertEquals(
        "wrong type paths", Arrays.asList(element(Collections.emptyList())), typePaths(field));
    ATypeElement componentType = field.type.innerTypes.get(element(Collections.emptyList()));
    Assert.assertNotNull("@B was not recorded on the component type", componentType.lookup("B"));
    Assert.assertNull("@A was recorded on the component type", componentType.lookup("A"));
  }

  /**
   * Tests that no entry is created for a nested type that bears no annotation. Such an entry would
   * be written to the JAIF as a content-free {@code inner-type} line.
   */
  @Test
  public void testNoEntryForUnannotatedNestedType() throws Exception {
    AField field =
        fieldOfStub(
            "package p;",
            "import java.util.List;",
            "import java.util.Map;",
            "class C {",
            "  List<Map<@A String, Integer>> f;",
            "}");
    // There is no entry for the unannotated `Map<...>` or `Integer`, only for `@A String`.
    Assert.assertEquals("wrong type paths", Arrays.asList(innerTypeArgument), typePaths(field));
    ATypeElement inner = field.type.innerTypes.get(innerTypeArgument);
    Assert.assertNotNull("@A was not recorded on the nested type argument", inner.lookup("A"));
  }

  /**
   * Tests that an annotation that {@code extractAnnotation} discards is not recorded as null, and
   * that an annotation next to it is still recorded.
   */
  @Test
  public void testDiscardedAnnotation() throws Exception {
    // `extractAnnotation` discards an annotation whose text contains `+`.
    AClass clazz =
        classOfStub(
            "package p;",
            "@A(\"x+y\") @B class C {",
            "  @A(\"x+y\") @B int f;",
            "  @A(\"x+y\") @B C() {}",
            "  @A(\"x+y\") @B void m(@A(\"x+y\") @B C this) {}",
            "}");
    assertOnlyB("the class", clazz);
    assertOnlyB("field f", clazz.fields.get("f"));
    Assert.assertEquals("wrong methods", 2, clazz.methods.size());
    for (AMethod method : clazz.methods.values()) {
      assertOnlyB(method.methodSignature, method);
      Assert.assertFalse(
          "null was recorded on the receiver of " + method.methodSignature,
          method.receiver.tlAnnotationsHere.contains(null));
    }
    assertOnlyB("the receiver type of m", clazz.methods.get("m()V").receiver.type);
  }

  /**
   * Asserts that {@code @B} is recorded on {@code elem}, and that null is not.
   *
   * @param description a description of {@code elem}, for failure messages
   * @param elem a scene element
   */
  private static void assertOnlyB(String description, AElement elem) {
    Assert.assertNotNull("no scene element for " + description, elem);
    Assert.assertFalse(
        "null was recorded on " + description, elem.tlAnnotationsHere.contains(null));
    Assert.assertNotNull("@B was not recorded on " + description, elem.lookup("B"));
  }

  /**
   * Tests that the annotations of a receiver parameter, including those on its type arguments, are
   * recorded on the receiver, and that a constructor's declaration annotations are not.
   */
  @Test
  public void testReceiverParameter() throws Exception {
    AScene scene =
        sceneOfStub(
            "package p;",
            "class C<T> {",
            "  @A C() {}",
            "  void m(@B C<@D T> this) {}",
            "  @G class Inner {",
            "    Inner(@E C<@F T> C.this, int i) {}",
            "  }",
            "}");
    AClass clazz = scene.classes.get("p.C");
    AMethod constructor = clazz.methods.get("<init>()V");
    Assert.assertNotNull("@A was not recorded on the constructor", constructor.lookup("A"));
    Assert.assertTrue(
        "an annotation was recorded on the constructor's receiver",
        constructor.receiver.tlAnnotationsHere.isEmpty());
    Assert.assertTrue(
        "an annotation was recorded on the constructor's receiver type",
        constructor.receiver.type.tlAnnotationsHere.isEmpty());

    ATypeElement methodRcvr = clazz.methods.get("m()V").receiver.type;
    Assert.assertNotNull("@B was not recorded on the receiver type of m", methodRcvr.lookup("B"));
    Assert.assertEquals(
        "wrong type paths for the receiver of m",
        Arrays.asList(outerTypeArgument),
        new ArrayList<>(methodRcvr.innerTypes.keySet()));
    Assert.assertNotNull(
        "@D was not recorded on the receiver's type argument",
        methodRcvr.innerTypes.get(outerTypeArgument).lookup("D"));

    AClass innerClass = scene.classes.get("p.C$Inner");
    Assert.assertNotNull("no scene element for class p.C$Inner", innerClass);
    Assert.assertNotNull("@G was not recorded on class Inner", innerClass.lookup("G"));
    Assert.assertNull("@G was recorded on class C", clazz.lookup("G"));
    AMethod innerConstructor = innerClass.methods.get("<init>(I)V");
    Assert.assertNotNull("no scene element for the constructor of Inner", innerConstructor);
    Assert.assertFalse(
        "the constructor of Inner was recorded on p.C", clazz.methods.containsKey("<init>(I)V"));
    ATypeElement innerRcvr = innerConstructor.receiver.type;
    Assert.assertNotNull(
        "@E was not recorded on the receiver type of Inner's constructor", innerRcvr.lookup("E"));
    Assert.assertNotNull(
        "@F was not recorded on the type argument of the receiver of Inner's constructor",
        innerRcvr.innerTypes.get(outerTypeArgument).lookup("F"));
  }

  /** Tests {@code getJVML} on wildcard types. */
  @Test
  public void testGetJVMLWildcard() {
    // The erasure of a wildcard is the erasure of its upper bound.
    assertJVML("Ljava/lang/Object;", parseWildcard("?"));
    assertJVML("Ljava/lang/Object;", parseWildcard("? super Number"));
    assertJVML("Ljava/lang/Number;", parseWildcard("? extends Number"));
  }

  /** Tests {@code getJVML} on types other than wildcards. */
  @Test
  public void testGetJVMLNonWildcard() {
    assertJVML("I", StaticJavaParser.parseType("int"));
    assertJVML("V", StaticJavaParser.parseType("void"));
    assertJVML("[[Ljava/lang/String;", StaticJavaParser.parseType("String[][]"));
  }

  /**
   * Parses a wildcard type. JavaParser cannot parse a wildcard on its own, so this parses a type
   * that has the wildcard as its sole type argument.
   *
   * @param wildcard a wildcard, in Java syntax
   * @return the AST node for {@code wildcard}
   */
  private static Type parseWildcard(String wildcard) {
    ClassOrInterfaceType type =
        (ClassOrInterfaceType) StaticJavaParser.parseType("java.util.List<" + wildcard + ">");
    return type.getTypeArguments().get().get(0);
  }

  /**
   * Asserts that {@code type} has the given JVML representation.
   *
   * @param expected the expected JVML representation
   * @param type a type
   */
  private void assertJVML(String expected, Type type) {
    Assert.assertEquals(type.asString(), expected, converter.getJVML(type));
  }

  /**
   * Returns the type path of the bound of the first type argument: {@code List<? extends HERE>}.
   *
   * @return the type path of the bound of the first type argument
   */
  private static List<TypePathEntry> bound() {
    return Arrays.asList(firstTypeArgument, wildcardBound);
  }

  /**
   * Returns the given type path, extended by one step from an array type to its component type.
   *
   * @param loc a type path that denotes an array type
   * @return the type path of the component type of the array type that {@code loc} denotes
   */
  private static List<TypePathEntry> element(List<TypePathEntry> loc) {
    List<TypePathEntry> result = new ArrayList<>(loc);
    result.add(arrayElement);
    return result;
  }

  /**
   * Returns the type paths at which the given field's type has annotations, in the order that the
   * JAIF writer would print them.
   *
   * @param field a scene element for a field
   * @return the type paths of the field's type's inner types
   */
  private static List<List<TypePathEntry>> typePaths(AField field) {
    return new ArrayList<>(field.type.innerTypes.keySet());
  }

  /**
   * Converts a stub file that declares a single class {@code p.C} with a single field {@code f},
   * and returns the field.
   *
   * @param lines the lines of the stub file
   * @return the scene element for field {@code f} of class {@code p.C}
   */
  private static AField fieldOfStub(String... lines) throws Exception {
    AField field = classOfStub(lines).fields.get("f");
    Assert.assertNotNull("no scene element for field f", field);
    return field;
  }

  /**
   * The class file of a class in a JAR file is the entry at its path, or, in a multi-release JAR
   * file, the versioned entry for its path that the class loader selects for the running JDK.
   */
  @Test
  public void testIsClassFileEntry() {
    Assert.assertTrue(ToIndexFileConverter.isClassFileEntry("p/C.class", "p/C.class"));
    Assert.assertTrue(
        ToIndexFileConverter.isClassFileEntry("META-INF/versions/9/p/C.class", "p/C.class"));
    Assert.assertTrue(
        ToIndexFileConverter.isClassFileEntry("META-INF/versions/17/p/C.class", "p/C.class"));
    Assert.assertFalse(ToIndexFileConverter.isClassFileEntry("q/p/C.class", "p/C.class"));
    Assert.assertFalse(
        ToIndexFileConverter.isClassFileEntry("META-INF/versions//p/C.class", "p/C.class"));
    Assert.assertFalse(
        ToIndexFileConverter.isClassFileEntry("META-INF/versions/x/p/C.class", "p/C.class"));
    Assert.assertFalse(
        ToIndexFileConverter.isClassFileEntry("META-INF/versions/9/q/p/C.class", "p/C.class"));
  }
}
