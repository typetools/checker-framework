// When inference chooses a bound through which to view an intersection type, it ignores the primary
// annotations of enclosing types, including those within a type argument that is not a wildcard.

import org.checkerframework.checker.tainting.qual.Tainted;
import org.checkerframework.checker.tainting.qual.Untainted;

public class IntersectionViewEnclosingPrimaryExact {
  static class Outer {
    class Inner<I> {}
  }

  static class GenericOuter<O> {
    class Inner<I> {}
  }

  interface Holder<E> {}

  interface TaintedOuter extends Holder<@Tainted Outer.@Tainted Inner<@Untainted String>> {}

  interface UntaintedOuter extends Holder<@Untainted Outer.@Tainted Inner<@Tainted String>> {}

  static <B> B getExact(Holder<@Untainted Outer.@Tainted Inner<B>> h) {
    throw new Error();
  }

  // Both bounds of H agree with the parameter type, so inference views H through the first one.
  static <H extends TaintedOuter & UntaintedOuter> void testExact(H h) {
    String value = getExact(h);
    @Untainted String clean = value;
  }

  static <H extends UntaintedOuter & TaintedOuter> void testExactReversed(H h) {
    String value = getExact(h);
    // :: error: [assignment]
    @Untainted String clean = value;
  }

  // A type parameter supplies the type argument of the enclosing type, and the parameter type of
  // getExactGeneric uses the default qualifier there, so this test does not depend on
  // https://github.com/typetools/checker-framework/issues/8170 .
  interface GenericHolder<O, I> extends Holder<GenericOuter<O>.Inner<I>> {}

  interface UntaintedOuterArg extends GenericHolder<@Untainted String, @Tainted String> {}

  interface TaintedOuterArg extends GenericHolder<@Tainted String, @Untainted String> {}

  static <B> B getExactGeneric(Holder<GenericOuter<@Tainted String>.Inner<B>> h) {
    throw new Error();
  }

  // The type arguments of enclosing types are not ignored, so only the second bound of H agrees
  // with the parameter type.
  static <H extends UntaintedOuterArg & TaintedOuterArg> void testEnclosingTypeArgument(H h) {
    String value = getExactGeneric(h);
    @Untainted String clean = value;
  }
}
