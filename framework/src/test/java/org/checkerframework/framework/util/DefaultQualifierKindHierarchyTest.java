package org.checkerframework.framework.util;

import java.lang.annotation.Annotation;
import java.util.Arrays;
import java.util.List;
import org.checkerframework.framework.qual.PolymorphicQualifier;
import org.checkerframework.framework.qual.SubtypeOf;
import org.checkerframework.javacutil.TypeSystemError;
import org.junit.Assert;
import org.junit.Test;

/** Tests for {@link DefaultQualifierKindHierarchy}. */
public class DefaultQualifierKindHierarchyTest {

  /** The top qualifier. */
  @SubtypeOf({})
  @interface Root {}

  /** A qualifier that is not top. */
  @SubtypeOf(Root.class)
  @interface Goo {}

  /** The bottom qualifier. */
  @SubtypeOf(Goo.class)
  @interface Bottom {}

  /** A polymorphic qualifier whose argument is not the top. */
  @PolymorphicQualifier(Goo.class)
  @interface PolyGoo {}

  /** A polymorphic qualifier whose argument is the top. */
  @PolymorphicQualifier(Root.class)
  @interface PolyRoot {}

  /** A non-top {@code @PolymorphicQualifier} argument is named in the error (issue #7652). */
  @Test
  public void polymorphicQualifierWithNonTopArgument() {
    List<Class<? extends Annotation>> quals =
        Arrays.asList(Root.class, Goo.class, Bottom.class, PolyGoo.class);
    TypeSystemError e =
        Assert.assertThrows(TypeSystemError.class, () -> new DefaultQualifierKindHierarchy(quals));
    Assert.assertEquals(
        "Polymorphic qualifier PolyGoo has invalid top Goo: the argument of @PolymorphicQualifier"
            + " must be a top qualifier. Top qualifiers: [Root]",
        e.getMessage());
  }

  /** A {@code @PolymorphicQualifier} whose argument is the top still builds. */
  @Test
  public void polymorphicQualifierWithTopArgument() {
    List<Class<? extends Annotation>> quals =
        Arrays.asList(Root.class, Goo.class, Bottom.class, PolyRoot.class);
    DefaultQualifierKindHierarchy h = new DefaultQualifierKindHierarchy(quals);
    Assert.assertEquals(1, h.getTops().size());
  }
}
