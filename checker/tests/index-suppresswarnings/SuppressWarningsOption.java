// Tests which checkers respect a warning suppression string that is supplied via the
// "suppressWarnings" option of the Index Checker or of one of its subcheckers.

import org.checkerframework.checker.index.qual.LTLengthOf;
import org.checkerframework.checker.index.qual.NonNegative;
import org.checkerframework.common.value.qual.IntRange;

public class SuppressWarningsOption {

  // The options suppress "from.greater.than.to" for the Index Checker.  The Constant Value Checker
  // issues that error.  The parent of the Constant Value Checker is not the Index Checker, but
  // another subchecker of the Index Checker.
  void suppressedInNestedSubchecker(@IntRange(from = 2, to = 1) int i) {}

  // The options suppress "array.access.unsafe.high" for the Index Checker, which issues that error.
  int suppressedInIndexChecker(int[] a, @NonNegative int i) {
    return a[i];
  }

  // The options do not suppress "array.access.unsafe.low" for the Lower Bound Checker, which issues
  // that error.
  int notSuppressed(int[] a, @LTLengthOf("#1") int i) {
    // :: error: [array.access.unsafe.low]
    return a[i];
  }
}
