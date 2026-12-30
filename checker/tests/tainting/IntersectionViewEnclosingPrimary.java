// Two views of an intersection type that differ only in the primary annotation of an enclosing type
// give an inference variable the same bounds.  So inference reduces the constraint on K before the
// constraint on H, whichever comes first, and views H through the bound that is consistent with K.

import org.checkerframework.checker.tainting.qual.Tainted;
import org.checkerframework.checker.tainting.qual.Untainted;

public class IntersectionViewEnclosingPrimary {
  static class Outer {
    class Inner<I> {}
  }

  interface Holder<E> {}

  interface InnerHolder<E> {}

  interface UntaintedHolder extends Holder<@Untainted String> {}

  interface TaintedHolder extends Holder<@Tainted String> {}

  interface UntaintedOuter extends InnerHolder<@Untainted Outer.@Tainted Inner<@Tainted String>> {}

  interface TaintedOuter extends InnerHolder<@Tainted Outer.@Tainted Inner<@Tainted String>> {}

  static <B> void holderFirst(Holder<B> h, InnerHolder<Outer.Inner<B>> k) {}

  static <B> void innerHolderFirst(InnerHolder<Outer.Inner<B>> k, Holder<B> h) {}

  static <H extends UntaintedHolder & TaintedHolder, K extends UntaintedOuter & TaintedOuter>
      void test(H h, K k) {
    holderFirst(h, k);
    innerHolderFirst(k, h);
  }
}
