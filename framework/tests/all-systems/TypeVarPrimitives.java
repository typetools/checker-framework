// Annotated versions in
// checker/tests/nullness/TypeVarPrimitivesNullness.java and
// checker/tests/interning/TypeVarPrimitivesInterning.java
public class TypeVarPrimitives {
  <T extends Long> void method(T tLong) {
    long l = tLong;
  }

  <T extends Long & Cloneable> void methodIntersection(T tLong) {
    long l = tLong;
  }

  // Regression tests for https://github.com/typetools/checker-framework/issues/8328.
  <T extends Integer> int add(T t) {
    return t + 1;
  }

  <T extends Long> long subtract(T t) {
    return 1 - t;
  }

  <T extends Integer> int assign(T t) {
    int result = t;
    return result;
  }

  <T extends Integer> boolean equality(T t) {
    return t == 1;
  }

  // A reference comparison: neither operand is unboxed.
  @SuppressWarnings("interning") // correct warning: a reference comparison of boxed values
  <T extends Integer> boolean referenceEquality(T t1, T t2) {
    return t1 == t2;
  }

  @SuppressWarnings("interning") // correct warning: a reference comparison of boxed values
  <T extends Boolean> boolean referenceEqualityBoolean(T t1, T t2) {
    return t1 != t2;
  }

  <T extends Integer> int conditional(boolean b, T t) {
    return b ? t : 0;
  }

  // The type of a conditional expression with a null operand is a reference type, here Integer.
  <T extends Integer> void conditionalWithNull(boolean b, T t) {
    Integer result = b ? t : null;
  }

  <T extends Integer> long bitwise(T t) {
    return t & 1L;
  }

  <T extends Integer> boolean lessThan(T t) {
    return t < 1;
  }

  <T extends Boolean> boolean booleanOps(T b) {
    return (b & true) || b == false;
  }

  <T extends Boolean> boolean compoundBoolean(T t) {
    boolean x = true;
    x &= t;
    x |= t;
    x ^= t;
    return x;
  }

  <T extends Integer> int unaryMinus(T t) {
    return -t;
  }

  <T extends Integer> int compoundAddition(T t) {
    int x = 1;
    x += t;
    return x;
  }

  @SuppressWarnings({
    "lowerbound:unary.increment", // https://github.com/typetools/checker-framework/issues/8375
    "upperbound:unary.increment" // https://github.com/typetools/checker-framework/issues/8375
  })
  <T extends Short> T preIncrement(T t) {
    ++t;
    return t;
  }

  <T extends Short> T postDecrement(T t) {
    t--;
    return t;
  }

  <T extends Integer> int postIncrementValue(T t) {
    return t++;
  }

  <T extends Character & Comparable<Character>> T incrementIntersection(T t) {
    t++;
    return t;
  }

  <T extends Integer> int shift(T t) {
    return t >> 1;
  }

  <T extends Boolean> int ifCondition(T b) {
    if (b) {
      return 1;
    }
    return 0;
  }

  <T extends Integer> int enhancedForArray(T[] ts) {
    int sum = 0;
    for (int x : ts) {
      sum += x;
    }
    return sum;
  }

  <T extends Integer> int enhancedForIterable(java.util.List<T> ts) {
    int sum = 0;
    for (int x : ts) {
      sum += x;
    }
    return sum;
  }

  // Assignment conversion unboxes and widens the result of the desugared next() call.
  <T extends Integer> long enhancedForWidening(Iterable<T> iterable) {
    long sum = 0;
    for (long l : iterable) {
      sum += l;
    }
    return sum;
  }

  <T extends Integer> long enhancedForWideningTypeVar(java.util.List<T> ts, T[] tArray) {
    long sum = 0;
    for (long x : ts) {
      sum += x;
    }
    for (long x : tArray) {
      sum += x;
    }
    return sum;
  }

  long captured(java.util.List<? extends Integer> l) {
    return l.get(0) * 2L;
  }

  long enhancedForWildcard(java.util.List<? extends Integer> l) {
    long sum = 0;
    for (int x : l) {
      sum += x;
    }
    for (long x : l) {
      sum += x;
    }
    return sum;
  }

  <T extends Integer> long enhancedForWildcardTypeVar(java.util.List<? extends T> l) {
    long sum = 0;
    for (int x : l) {
      sum += x;
    }
    for (long x : l) {
      sum += x;
    }
    return sum;
  }

  abstract static class IntegerBox<T extends Integer> implements Iterable<T> {}

  // The capture of the wildcard is bounded by Integer, the declared bound of T.
  long enhancedForUnboundedWildcard(IntegerBox<?> box) {
    long sum = 0;
    for (int x : box) {
      sum += x;
    }
    for (long x : box) {
      sum += x;
    }
    return sum;
  }

  // The capture of the wildcard is bounded by Integer, the greatest lower bound of the wildcard's
  // bound, Number, and the declared bound of T.
  long enhancedForNumberWildcard(IntegerBox<? extends Number> box) {
    long sum = 0;
    for (int x : box) {
      sum += x;
    }
    for (long x : box) {
      sum += x;
    }
    return sum;
  }
}
