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
import java.util.function.Function;
import org.checkerframework.checker.tainting.qual.PolyTainted;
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
        // :: error: [assignment]
        @Untainted String y = l.get(0);
      }
      x = t;
    }
  }

  // The type argument of the type of `l` changes between iterations.  Unlike in
  // `componentTypeArgument`, `l` does not depend on a binding variable, so its type is cached from
  // the first iteration, when `l` has type `List<@Untainted String>`.
  void varLocalVariable(@Untainted String u, @Tainted String t, boolean b) {
    String x = u;
    while (b) {
      var l = boxList(x).t();
      // TODO: false negative; see https://github.com/typetools/checker-framework/issues/602
      @Untainted String y = l.get(0);
      x = t;
    }
  }

  record ListHolder(List<String> l) {
    @SuppressWarnings("tainting") // the field's type is not @PolyTainted
    public @PolyTainted List<@PolyTainted String> l(@PolyTainted ListHolder this) {
      return l;
    }
  }

  // The type argument of the type of `l` depends on the refined qualifier of `h`, which is
  // @Tainted on the second iteration.  The type of `l` must not be cached from the first
  // iteration.
  void refinedReceiver(@Untainted ListHolder u, @Tainted ListHolder t, boolean b) {
    ListHolder h = u;
    while (b) {
      if (h instanceof ListHolder(var l)) {
        // :: error: [assignment]
        List<@Untainted String> y = l;
        // :: error: [assignment]
        @Untainted String z = l.get(0);
        // :: error: [assignment]
        @Untainted String w = l.get(0).trim();
      }
      h = t;
    }
  }

  // The type of `copy`, which is declared using `var`, depends on the type of `l`.  It must not be
  // cached from the first iteration.
  void refinedReceiverVarCopy(@Untainted ListHolder u, @Tainted ListHolder t, boolean b) {
    ListHolder h = u;
    while (b) {
      if (h instanceof ListHolder(var l)) {
        var copy = l;
        copy.size();
        var copy2 = copy;
        copy2.size();
        // :: error: [assignment]
        List<@Untainted String> y = copy2;
        // :: error: [assignment]
        @Untainted String z = copy2.get(0);
      }
      h = t;
    }
  }

  record Rows(List<List<String>> l) {
    @SuppressWarnings("tainting") // the field's type is not @PolyTainted
    public @PolyTainted List<@PolyTainted List<@PolyTainted String>> l(@PolyTainted Rows this) {
      return l;
    }
  }

  static <A, B> B applyToElement(List<A> l, Function<? super A, ? extends B> f) {
    throw new Error();
  }

  // The type of the lambda parameter `row` depends on the type of `l`.  The types of `row`
  // and of `row.get(0)` must not be cached from the first iteration.
  void lambdaParameter(@Untainted Rows u, @Tainted Rows t, boolean b) {
    Rows h = u;
    while (b) {
      if (h instanceof Rows(var l)) {
        var y = applyToElement(l, row -> row.get(0));
        // :: error: [assignment]
        @Untainted String z = y;
        l.stream()
            .map(row -> row.get(0))
            .forEach(s -> {
              // :: error: [assignment]
              @Untainted String w = s;
            });
      }
      h = t;
    }
  }

  // The type of `row` depends on the type of `l`, and the lambda's body uses `row` in the
  // initializer of a `var` variable and in a nested lambda.
  void lambdaParameterUsedInBody(@Untainted Rows u, @Tainted Rows t, boolean b) {
    Rows h = u;
    while (b) {
      if (h instanceof Rows(var l)) {
        var y =
            applyToElement(
                l,
                row -> {
                  var copy = row;
                  return copy.get(0);
                });
        // :: error: [assignment]
        @Untainted String z = y;
        var y2 = applyToElement(l, row -> applyToElement(row, s -> s));
        // :: error: [assignment]
        @Untainted String z2 = y2;
      }
      h = t;
    }
  }

  // The type of `row` is the same in every iteration.
  void lambdaParameterUntainted(@Untainted Rows u, boolean b) {
    while (b) {
      if (u instanceof Rows(var l)) {
        var y = applyToElement(l, row -> row.get(0));
        @Untainted String z = y;
      }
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
