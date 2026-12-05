package org.checkerframework.javacutil;

import com.sun.source.util.JavacTask;
import java.util.Collections;
import java.util.Map;
import javax.lang.model.element.TypeElement;
import javax.lang.model.util.Elements;
import javax.tools.JavaCompiler;
import javax.tools.ToolProvider;
import org.junit.Assert;
import org.junit.Test;

/** Tests for {@link TypesUtils#getClassFromType}. */
public class GetClassFromTypeTest {

  /** Creates a new GetClassFromTypeTest. */
  public GetClassFromTypeTest() {}

  /**
   * Returns the class that {@link TypesUtils#getClassFromType} returns for the type of the class
   * whose canonical name is {@code canonicalName}.
   *
   * @param canonicalName the canonical name of a class, such as "java.util.Map.Entry"
   * @return the class that {@link TypesUtils#getClassFromType} returns for the class's type
   */
  private static Class<?> getClassFromTypeOf(String canonicalName) {
    JavaCompiler compiler = ToolProvider.getSystemJavaCompiler();
    JavacTask task =
        (JavacTask)
            compiler.getTask(
                null, null, null, null, Collections.emptyList(), Collections.emptyList());
    Elements elements = task.getElements();
    TypeElement typeElement = elements.getTypeElement(canonicalName);
    Assert.assertNotNull(canonicalName, typeElement);
    return TypesUtils.getClassFromType(typeElement.asType());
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
}
