package org.checkerframework.javacutil;

import com.sun.tools.javac.main.JavaCompiler;
import com.sun.tools.javac.processing.JavacProcessingEnvironment;
import com.sun.tools.javac.util.Context;
import java.util.Arrays;
import java.util.Collections;
import javax.lang.model.element.AnnotationMirror;
import javax.lang.model.util.Elements;
import org.junit.Assert;
import org.junit.Test;

/** Tests for the bulk operations of {@link AnnotationMirrorSet}. */
public class AnnotationMirrorSetTest {

  /** Creates a new AnnotationMirrorSetTest. */
  public AnnotationMirrorSetTest() {}

  /** An {@code @Deprecated} annotation. */
  private static final AnnotationMirror deprecated;

  /** An {@code @Override} annotation. */
  private static final AnnotationMirror override;

  static {
    Context context = new Context();
    Elements elements = JavacProcessingEnvironment.instance(context).getElementUtils();
    JavaCompiler javac = JavaCompiler.instance(context);
    // The list of modules must be initialized before entering symbols.
    javac.initModules(com.sun.tools.javac.util.List.nil());
    javac.enterDone();
    deprecated = AnnotationBuilder.fromClass(elements, Deprecated.class);
    override = AnnotationBuilder.fromClass(elements, Override.class);
  }

  /** {@code addAll} returns true if and only if it adds an element. */
  @Test
  public void addAllResult() {
    AnnotationMirrorSet set = new AnnotationMirrorSet(deprecated);
    Assert.assertFalse(set.addAll(Collections.emptySet()));
    Assert.assertFalse(set.addAll(Collections.singleton(deprecated)));
    Assert.assertTrue(set.addAll(Arrays.asList(override, deprecated)));
    Assert.assertEquals(2, set.size());
  }

  /** {@code removeAll} returns true if and only if it removes an element. */
  @Test
  public void removeAllResult() {
    AnnotationMirrorSet set = new AnnotationMirrorSet(deprecated);
    Assert.assertFalse(set.removeAll(Collections.emptySet()));
    Assert.assertFalse(set.removeAll(Collections.singleton(override)));
    Assert.assertTrue(set.removeAll(Arrays.asList(deprecated, "not an annotation")));
    Assert.assertTrue(set.isEmpty());
  }

  /** {@code removeAll} works when its argument is the receiver. */
  @Test
  public void removeAllSelf() {
    AnnotationMirrorSet set = new AnnotationMirrorSet(Arrays.asList(deprecated, override));
    Assert.assertTrue(set.removeAll(set));
    Assert.assertTrue(set.isEmpty());
  }

  /** {@code retainAll} returns true if and only if it removes an element. */
  @Test
  public void retainAllResult() {
    AnnotationMirrorSet set = new AnnotationMirrorSet(Arrays.asList(deprecated, override));
    Assert.assertFalse(set.retainAll(Arrays.asList(override, deprecated, "not an annotation")));
    Assert.assertEquals(2, set.size());
    Assert.assertTrue(set.retainAll(Arrays.asList(deprecated, "not an annotation")));
    Assert.assertEquals(new AnnotationMirrorSet(deprecated), set);
  }

  /** {@code retainAll} does not change an unmodifiable set. */
  @Test
  public void retainAllUnmodifiable() {
    AnnotationMirrorSet set =
        AnnotationMirrorSet.unmodifiableSet(Arrays.asList(deprecated, override));
    Assert.assertThrows(
        UnsupportedOperationException.class,
        () -> set.retainAll(Collections.singleton(deprecated)));
    Assert.assertEquals(2, set.size());
  }
}
