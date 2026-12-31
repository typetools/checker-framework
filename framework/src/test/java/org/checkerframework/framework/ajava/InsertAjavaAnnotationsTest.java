package org.checkerframework.framework.ajava;

import com.sun.source.util.JavacTask;
import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import javax.lang.model.util.Elements;
import javax.tools.ToolProvider;
import org.junit.Assert;
import org.junit.Test;

/** Tests for {@link InsertAjavaAnnotations}. */
public class InsertAjavaAnnotationsTest {

  /** Creates a new InsertAjavaAnnotationsTest. */
  public InsertAjavaAnnotationsTest() {}

  /**
   * Returns {@code javaSource}, with the annotations of {@code ajavaSource} inserted.
   *
   * @param ajavaSource the contents of an ajava file
   * @param javaSource the contents of the corresponding Java file, whose line separator is "\n"
   * @return {@code javaSource}, with the annotations of {@code ajavaSource} inserted
   */
  private static String insertAnnotations(String ajavaSource, String javaSource) {
    JavacTask javacTask =
        (JavacTask)
            ToolProvider.getSystemJavaCompiler()
                .getTask(null, null, null, Collections.emptyList(), null, Collections.emptyList());
    Elements elements = javacTask.getElements();
    InputStream ajavaStream =
        new ByteArrayInputStream(ajavaSource.getBytes(StandardCharsets.UTF_8));
    return new InsertAjavaAnnotations(elements).insertAnnotations(ajavaStream, javaSource, "\n");
  }

  /**
   * Tests insertion into a field initializer that adds string literals, when the ajava file
   * contains their concatenation. Whole-program inference writes such an ajava file.
   */
  @Test
  public void testConcatenatedStringLiteralsInInitializer() {
    Assert.assertEquals(
        """
        class C {
          Object o = (@Deprecated String) FOO + "a" + "b" + "c" + (@Deprecated String) FOO;
          @Deprecated
          Object after;
        }
        """,
        insertAnnotations(
            """
            class C {
              Object o = (@Deprecated String) FOO + "abc" + (@Deprecated String) FOO;
              @Deprecated
              Object after;
            }
            """,
            """
            class C {
              Object o = (String) FOO + "a" + "b" + "c" + (String) FOO;
              Object after;
            }
            """));
  }

  /**
   * Tests insertion into an annotation declaration whose member has a default value that adds
   * string literals, when the ajava file contains their concatenation.
   */
  @Test
  public void testConcatenatedStringLiteralsInDefaultValue() {
    Assert.assertEquals(
        """
        @interface A {
          String value() default FOO + "a" + "b";
          @Deprecated
          Object after = null;
        }
        """,
        insertAnnotations(
            """
            @interface A {
              String value() default FOO + "ab";
              @Deprecated
              Object after = null;
            }
            """,
            """
            @interface A {
              String value() default FOO + "a" + "b";
              Object after = null;
            }
            """));
  }
}
