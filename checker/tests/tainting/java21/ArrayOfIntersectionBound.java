// @below-java21-jdk-skip-test

// @infer-jaifs-skip-test
// @infer-ajava-skip-test
// @infer-stubs-skip-test

import org.checkerframework.checker.tainting.qual.Tainted;
import org.checkerframework.checker.tainting.qual.Untainted;

// V[] is a subtype of Runnable[] when Runnable is a bound of V other than the leftmost one, even
// though the erasure of V[] is Number[].
public class ArrayOfIntersectionBound {

  record Box<T>(T value) {}

  static <V extends Number & Runnable> void secondaryBound(Box<V @Untainted []> b) {
    if (b instanceof Box<? extends Runnable[]>(var x)) {
      Runnable @Untainted [] r = x;
      Runnable[] rr = x;
    }
  }

  static <V extends Number & Runnable> void secondaryBoundTainted(Box<V @Tainted []> b) {
    if (b instanceof Box<? extends Runnable[]>(var x)) {
      // :: error: [assignment]
      Runnable @Untainted [] r = x;
    }
  }

  static <V extends Number & Runnable> void firstBound(Box<V @Untainted []> b) {
    if (b instanceof Box<? extends Number[]>(var x)) {
      Number @Untainted [] n = x;
    }
  }
}
