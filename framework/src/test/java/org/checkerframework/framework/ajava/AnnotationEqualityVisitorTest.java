package org.checkerframework.framework.ajava;

import com.github.javaparser.StaticJavaParser;
import com.github.javaparser.ast.CompilationUnit;
import org.junit.Assert;
import org.junit.Test;

/** Tests for {@link AnnotationEqualityVisitor}. */
public class AnnotationEqualityVisitorTest {

  /** Creates a new AnnotationEqualityVisitorTest. */
  public AnnotationEqualityVisitorTest() {}

  /**
   * Returns true if {@link AnnotationEqualityVisitor} finds that the two compilation units have the
   * same annotations.
   *
   * @param source1 the source code of a compilation unit
   * @param source2 the source code of a compilation unit that is the same except for annotations
   * @return true if the two compilation units have the same annotations
   */
  private static boolean annotationsMatch(String source1, String source2) {
    CompilationUnit cu1 = StaticJavaParser.parse(source1);
    CompilationUnit cu2 = StaticJavaParser.parse(source2);
    AnnotationEqualityVisitor visitor = new AnnotationEqualityVisitor();
    cu1.accept(visitor, cu2);
    return visitor.getAnnotationsMatch();
  }

  /**
   * Tests that the visitor compares the values of the named elements of an annotation that is a
   * default value, whatever kind of expression each value is.
   */
  @Test
  public void testNamedElementsInDefaultValue() {
    String source =
        "@interface A { B value() default"
            + " @B(a = Foo.BAR, b = BAZ, c = Foo.class, d = (int) 1L, e = @C(f = Foo.BAR)); }";
    Assert.assertTrue(annotationsMatch(source, source));
  }

  /** Tests that the visitor finds a mismatched annotation within the value of a named element. */
  @Test
  public void testMismatchWithinNamedElement() {
    Assert.assertFalse(
        annotationsMatch(
            "@interface A { B value() default @B(x = (@D int) 1); }",
            "@interface A { B value() default @B(x = (int) 1); }"));
  }
}
