// @below-java21-jdk-skip-test

// @infer-jaifs-skip-test
// @infer-ajava-skip-test
// @infer-stubs-skip-test

// A record pattern invokes the accessor of each record component only on a value that it matches,
// which is never null, so a @Nullable matched value satisfies the accessor's @NonNull receiver.

import org.checkerframework.checker.nullness.qual.Nullable;

public class RecordPatternAccessorReceiver {

  record Inner(String s) {}

  record Outer(@Nullable Inner inner) {}

  void topLevel(@Nullable Inner r) {
    if (r instanceof Inner(var s)) {
      s.toString();
    }
  }

  void switchSelector(@Nullable Object o) {
    switch (o) {
      case Inner(var s) -> s.toString();
      case null, default -> {}
    }
  }

  void nested(Outer o) {
    if (o instanceof Outer(Inner(var s))) {
      s.toString();
    }
  }
}
