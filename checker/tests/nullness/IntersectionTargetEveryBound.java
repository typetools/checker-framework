// A lambda or a method reference whose target is an intersection type must satisfy the type of
// each method of every bound through which a call can run it, not only the type of the functional
// interface method.  In `(Wide & Narrow<@Nullable String>) () -> null`, the functional interface
// method is `Narrow.get`, but a call through `Wide.get`, whose return type is non-null, can also
// run the lambda.

import org.checkerframework.checker.nullness.qual.Nullable;

public class IntersectionTargetEveryBound {

  interface Wide {
    Object get();
  }

  interface Narrow<T> {
    T get();
  }

  static @Nullable String nullableString() {
    return null;
  }

  static String string() {
    return "";
  }

  void lambdas() {
    // :: error: [return]
    Wide w1 = (Wide & Narrow<@Nullable String>) () -> null;
    Wide w2 = (Wide & Narrow<@Nullable String>) () -> "";
    Wide w3 =
        (Wide & Narrow<@Nullable String>)
            () -> {
              // :: error: [return]
              return null;
            };
    Wide w4 =
        (Wide & Narrow<@Nullable String>)
            () -> {
              return "";
            };
  }

  void methodReferences() {
    // :: error: [methodref.return]
    Wide w1 = (Wide & Narrow<@Nullable String>) IntersectionTargetEveryBound::nullableString;
    Wide w2 = (Wide & Narrow<@Nullable String>) IntersectionTargetEveryBound::string;
  }

  interface NullableSink {
    void accept(@Nullable Object o);
  }

  interface Sink<T> {
    void accept(T t);
  }

  void parameters() {
    // :: error: [lambda.param]
    Object s1 = (NullableSink & Sink<Object>) (Object o) -> o.toString();
    Object s2 = (NullableSink & Sink<Object>) (@Nullable Object o) -> {};
  }

  static <T extends Wide & Narrow<@Nullable String>> void takeWideNarrow(T t) {}

  void inferredTarget() {
    // :: error: [methodref.return]
    takeWideNarrow(IntersectionTargetEveryBound::nullableString);
    takeWideNarrow(IntersectionTargetEveryBound::string);
  }
}
