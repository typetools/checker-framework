import org.checkerframework.checker.nullness.qual.Nullable;
import org.checkerframework.checker.nullness.qual.PolyNull;

// @below-java21-jdk-skip-test

// None of the WPI formats supports the new Java 21 language features, so skip inference until they
// do.
// @infer-jaifs-skip-test
// @infer-ajava-skip-test
// @infer-stubs-skip-test

// A record pattern matches only a non-null value (JLS 14.30.2), so a @PolyNull accessor returns a
// non-null value to the pattern even when the matched expression is @Nullable.
public class RecordPatternPolyNullAccessor {

  record R(String value) {
    @SuppressWarnings("nullness") // the field's type is not @PolyNull
    public @PolyNull String value(@PolyNull R this) {
      return value;
    }
  }

  void nullableMatched(@Nullable Object o, @Nullable R r) {
    if (r instanceof R(var s)) {
      s.length();
    }
    if (r instanceof R(String s)) {
      s.length();
    }
    if (o instanceof R(var s)) {
      s.length();
    }
    switch (r) {
      case R(var s) -> s.length();
      case null -> {}
    }
  }
}
