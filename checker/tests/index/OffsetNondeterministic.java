// The Index Checker must not cancel two calls to a nondeterministic method, because the calls might
// return different values.  For example, `next() - next()` is not necessarily 0.

import org.checkerframework.checker.index.qual.LTLengthOf;
import org.checkerframework.checker.index.qual.LessThan;
import org.checkerframework.checker.index.qual.Positive;
import org.checkerframework.dataflow.qual.Pure;

public abstract class OffsetNondeterministic {
  abstract int next();

  @Pure
  abstract int size();

  void nondeterministicDifference(int[] a, @LTLengthOf("#1") int i) {
    // :: error: [assignment]
    @LTLengthOf("a") int bad = i + (next() - next());
  }

  void nondeterministicSubexpression(int[] a, @LTLengthOf("#1") int i) {
    // :: error: [assignment]
    @LTLengthOf("a") int bad = i + (next() * 2 - next() * 2);
  }

  void nondeterministicSeparateOperands(int[] a, @LTLengthOf("#1") int i) {
    // :: error: [assignment]
    @LTLengthOf("a") int bad = i + next() - next();
  }

  void nondeterministicMinuend(@LessThan("5") int small) {
    // :: error: [assignment]
    @Positive int bad = (next() - next() + 5) - small;
  }

  void deterministicLocal(int[] a, int n, @LTLengthOf("#1") int i) {
    @LTLengthOf("a") int ok = i + (n - n);
  }

  void deterministicCall(int[] a, @LTLengthOf("#1") int i) {
    @LTLengthOf("a") int ok = i + (size() - size());
  }

  void deterministicMinuend(int n, @LessThan("5") int small) {
    @Positive int ok = (n - n + 5) - small;
  }
}
