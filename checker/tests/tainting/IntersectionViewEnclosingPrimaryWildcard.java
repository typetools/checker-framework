// When inference chooses a bound through which to view an intersection type, it ignores the primary
// annotations of enclosing types, including those within the bound of a wildcard.

import org.checkerframework.checker.tainting.qual.Tainted;
import org.checkerframework.checker.tainting.qual.Untainted;

public class IntersectionViewEnclosingPrimaryWildcard {
  static class Outer {
    class Inner<I> {}
  }

  interface Holder<E> {}

  interface TaintedOuter extends Holder<@Tainted Outer.@Tainted Inner<@Untainted String>> {}

  interface UntaintedOuter extends Holder<@Untainted Outer.@Tainted Inner<@Tainted String>> {}

  static <B> B getExtends(Holder<? extends @Untainted Outer.@Tainted Inner<B>> h) {
    throw new Error();
  }

  // Both bounds of H agree with the parameter type, so inference views H through the first one.
  static <H extends TaintedOuter & UntaintedOuter> void testExtends(H h) {
    String value = getExtends(h);
    @Untainted String clean = value;
  }

  interface UntaintedOuter2 extends Holder<@Untainted Outer.@Tainted Inner<@Untainted String>> {}

  interface TaintedOuter2 extends Holder<@Tainted Outer.@Tainted Inner<@Tainted String>> {}

  static <B> B getSuper(Holder<? super @Tainted Outer.@Tainted Inner<B>> h) {
    throw new Error();
  }

  // As above, but the wildcard has a lower bound.
  static <H extends UntaintedOuter2 & TaintedOuter2> void testSuper(H h) {
    String value = getSuper(h);
    @Untainted String clean = value;
  }
}
