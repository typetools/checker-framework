package org.checkerframework.javacutil;

import com.sun.source.util.JavacTask;
import java.util.Collections;
import java.util.Map;
import javax.lang.model.element.TypeElement;
import javax.lang.model.type.ArrayType;
import javax.tools.JavaCompiler;
import javax.tools.ToolProvider;
import org.junit.Assert;
import org.junit.Test;

/** Tests for {@link TypesUtils#getClassFromType}. */
public class GetClassFromTypeTest {

  /** Creates a new GetClassFromTypeTest. */
  public GetClassFromTypeTest() {}

  /**
   * Returns a new javac task that compiles no files.
   *
   * @return a new javac task that compiles no files
   */
  private static JavacTask newTask() {
    JavaCompiler compiler = ToolProvider.getSystemJavaCompiler();
    return (JavacTask)
        compiler.getTask(null, null, null, null, Collections.emptyList(), Collections.emptyList());
  }

  /**
   * Returns the element of the class whose canonical name is {@code canonicalName}.
   *
   * @param task a javac task
   * @param canonicalName the canonical name of a class, such as "java.util.Map.Entry"
   * @return the element of the class, as {@code task} looks it up
   */
  private static TypeElement getTypeElement(JavacTask task, String canonicalName) {
    TypeElement typeElement = task.getElements().getTypeElement(canonicalName);
    Assert.assertNotNull(canonicalName, typeElement);
    return typeElement;
  }

  /**
   * Returns the class that {@link TypesUtils#getClassFromType} returns for the type of the class
   * whose canonical name is {@code canonicalName}.
   *
   * @param canonicalName the canonical name of a class, such as "java.util.Map.Entry"
   * @return the class that {@link TypesUtils#getClassFromType} returns for the class's type
   */
  private static Class<?> getClassFromTypeOf(String canonicalName) {
    return TypesUtils.getClassFromType(getTypeElement(newTask(), canonicalName).asType());
  }

  /** A top-level class yields its class. */
  @Test
  public void testTopLevelClass() {
    Assert.assertEquals(String.class, getClassFromTypeOf("java.lang.String"));
  }

  /** A nested class yields its class, not {@code Object.class}. */
  @Test
  public void testNestedClass() {
    Assert.assertEquals(Map.Entry.class, getClassFromTypeOf("java.util.Map.Entry"));
  }

  /** An array of a nested class yields its class, not {@code Object[].class}. */
  @Test
  public void testArrayOfNestedClass() {
    JavacTask task = newTask();
    ArrayType arrayType =
        task.getTypes().getArrayType(getTypeElement(task, "java.util.Map.Entry").asType());
    Assert.assertEquals(Map.Entry[].class, TypesUtils.getClassFromType(arrayType));
  }

  /** A class whose static initializer throws an exception. */
  static class ThrowingInitializer {
    /** A field whose initializer throws NumberFormatException. */
    static final int VALUE = Integer.parseInt("not a number");

    /** Creates a new ThrowingInitializer. */
    ThrowingInitializer() {}
  }

  /** A class whose static initializer throws yields its class, without running the initializer. */
  @Test
  public void testThrowingInitializer() {
    Assert.assertEquals(
        ThrowingInitializer.class,
        getClassFromTypeOf(
            "org.checkerframework.javacutil.GetClassFromTypeTest.ThrowingInitializer"));
  }
}
