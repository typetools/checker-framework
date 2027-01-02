// When inference chooses a bound through which to view an intersection type, a polymorphic qualifier
// in the parameter type does not distinguish the bounds, because it is not fixed.  Each test views H
// through its second bound, which is the only one that agrees with the fixed type argument @Tainted
// String and which makes B @Untainted String.

import org.checkerframework.checker.tainting.qual.PolyTainted;
import org.checkerframework.checker.tainting.qual.Tainted;
import org.checkerframework.checker.tainting.qual.Untainted;

public class IntersectionViewPolymorphic {
  interface Holder<E> {}

  interface Pair<P1, P2> {}

  interface TaintedUntainted extends Holder<@Tainted Pair<@Tainted String, @Untainted String>> {}

  interface UntaintedTainted extends Holder<@Tainted Pair<@Untainted String, @Tainted String>> {}

  static <B> B getDeclared(Holder<@PolyTainted Pair<B, @Tainted String>> h) {
    throw new Error();
  }

  static <H extends TaintedUntainted & UntaintedTainted> void testDeclared(H h) {
    String value = getDeclared(h);
    @Untainted String clean = value;
  }

  interface TaintedUntaintedArray
      extends Holder<Pair<@Tainted String, @Untainted String> @Tainted []> {}

  interface UntaintedTaintedArray
      extends Holder<Pair<@Untainted String, @Tainted String> @Tainted []> {}

  static <B> B getArray(Holder<Pair<B, @Tainted String> @PolyTainted []> h) {
    throw new Error();
  }

  static <B> B getExtendsArray(Holder<? extends Pair<B, @Tainted String> @PolyTainted []> h) {
    throw new Error();
  }

  static <H extends TaintedUntaintedArray & UntaintedTaintedArray> void testArray(H h) {
    String value = getArray(h);
    @Untainted String clean = value;
  }

  static <H extends TaintedUntaintedArray & UntaintedTaintedArray> void testExtendsArray(H h) {
    String value = getExtendsArray(h);
    @Untainted String clean = value;
  }

  interface Holder2<E1, E2> {}

  interface TaintedUntainted2 extends Holder2<@Tainted String, @Untainted String> {}

  interface UntaintedTainted2 extends Holder2<@Untainted String, @Tainted String> {}

  static <B> B getTopLevel(@PolyTainted Holder2<B, @Tainted String> h) {
    throw new Error();
  }

  // The polymorphic qualifier is on the parameter type itself.
  static <H extends TaintedUntainted2 & UntaintedTainted2> void testTopLevel(H h) {
    String value = getTopLevel(h);
    @Untainted String clean = value;
  }
}
