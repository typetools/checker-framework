// @below-java21-jdk-skip-test

// @infer-jaifs-skip-test
// @infer-ajava-skip-test
// @infer-stubs-skip-test

// The type of a record pattern is inferred from the type of the matched expression.  In a loop, a
// later iteration of the dataflow analysis can change the type of the matched expression, and the
// type of each pattern variable must reflect that change, even though the Checker Framework caches
// the type of a method invocation:
// https://github.com/typetools/checker-framework/issues/602

import java.util.List;
import org.checkerframework.checker.tainting.qual.Tainted;
import org.checkerframework.checker.tainting.qual.Untainted;

public class RecordPatternInLoop {

  record Box<T>(T t) {}

  static <T> Box<T> box(T t) {
    return new Box<>(t);
  }

  static <T> Box<List<T>> boxList(T t) {
    throw new Error();
  }

  // `x` is @Tainted on the second iteration.
  void componentType(@Untainted String u, @Tainted String t, boolean b) {
    String x = u;
    while (b) {
      if (box(x) instanceof Box(var s)) {
        // :: error: [assignment]
        @Untainted String y = s;
      }
      x = t;
    }
  }

  void componentTypeArgument(@Untainted String u, @Tainted String t, boolean b) {
    String x = u;
    while (b) {
      if (boxList(x) instanceof Box(var l)) {
        // TODO: false negative.  The cache of expression types holds the type of the identifier
        // `l` from the first iteration, when `l` has type `List<@Untainted String>`.  A `var`
        // local variable has the same false negative; see `varLocalVariable` below and
        // https://github.com/typetools/checker-framework/issues/602
        @Untainted String y = l.get(0);
      }
      x = t;
    }
  }

  // The type argument of the type of `l` changes between iterations.
  void varLocalVariable(@Untainted String u, @Tainted String t, boolean b) {
    String x = u;
    while (b) {
      var l = boxList(x).t();
      // TODO: false negative; see https://github.com/typetools/checker-framework/issues/602
      @Untainted String y = l.get(0);
      x = t;
    }
  }

  record Pair<A, B>(A a, B b) {}

  // Only the first type argument of the matched type differs between iterations.
  void firstTypeArgument(@Untainted String u, @Tainted String t, boolean b) {
    String x = u;
    while (b) {
      // :: error: [assignment]
      if (new Pair<>(x, u) instanceof Pair(@Untainted String first, String second)) {}
      x = t;
    }
  }

  void firstTypeArgumentVar(@Untainted String u, @Tainted String t, boolean b) {
    String x = u;
    while (b) {
      if (new Pair<>(x, u) instanceof Pair(var first, var second)) {
        // :: error: [assignment]
        @Untainted String y = first;
        // The second type argument is @Untainted in every iteration.
        @Untainted String z = second;
      }
      x = t;
    }
  }

  // The type argument of the type of `inner` differs between iterations.
  void nestedNewClassVar(@Untainted String u, @Tainted String t, boolean b) {
    String x = u;
    while (b) {
      if (new Box<>(new Box<>(x)) instanceof Box(var inner)) {
        // :: error: [assignment]
        @Untainted String y = inner.t();
      }
      x = t;
    }
  }

  // A field access on `inner`, and a `var` local variable initialized from `inner`, have the type
  // of `inner` in the current iteration.
  void nestedNewClassVarUses(@Untainted String u, @Tainted String t, boolean b) {
    String x = u;
    while (b) {
      if (new Box<>(new Box<>(x)) instanceof Box(var inner)) {
        // :: error: [assignment]
        @Untainted String y = inner.t;
        var copy = inner;
        var copy2 = copy;
        // :: error: [assignment]
        @Untainted String z = copy2.t();
      }
      x = t;
    }
  }

  // The declared type of `bx` does not depend on the dataflow analysis.
  void declaredMatchedType(@Untainted String u, @Tainted String t, boolean b) {
    String x = u;
    while (b) {
      Box<List<String>> bx = boxList(x);
      if (bx instanceof Box(var l)) {
        // :: error: [assignment]
        @Untainted String y = l.get(0);
      }
      x = t;
    }
  }
}
