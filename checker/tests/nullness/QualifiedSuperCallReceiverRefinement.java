// A qualified superclass constructor invocation such as `outer.super(...)` tests `outer` for null
// before it evaluates the arguments (JLS 8.8.7.1), so the arguments may assume that `outer` is
// non-null.

import org.checkerframework.checker.nullness.qual.Nullable;

class QualifiedSuperCallReceiverRefinementOuter {
  int number;

  class Inner {
    Inner(int i) {}
  }
}

public class QualifiedSuperCallReceiverRefinement
    extends QualifiedSuperCallReceiverRefinementOuter.Inner {
  QualifiedSuperCallReceiverRefinement(@Nullable QualifiedSuperCallReceiverRefinementOuter outer) {
    // :: error: (dereference.of.nullable)
    outer.super(
        // No error:  `outer` is non-null here.
        outer.number);
  }
}
