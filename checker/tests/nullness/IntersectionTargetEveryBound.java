// A lambda or a method reference whose target is an intersection type must satisfy the type of
// each method of every bound through which a call can run it, not only the type of the functional
// interface method.  In `(Wide & Narrow<@Nullable String>) () -> null`, the functional interface
// method is `Narrow.get`, but a call through `Wide.get`, whose return type is non-null, can also
// run the lambda.

import org.checkerframework.checker.nullness.qual.Nullable;
import org.checkerframework.checker.nullness.qual.PolyNull;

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

  // Inherits `Wide.get` and `Narrow.get`, neither of which overrides the other, so no check of a
  // declaration compares them.
  interface Both extends Wide, Narrow<@Nullable String> {}

  void inheritedSiblings() {
    // :: error: [return]
    Object b1 = (Both & java.io.Serializable) () -> null;
    // :: error: [return]
    Both b2 = () -> null;
    Both b3 = () -> "";
    // :: error: [methodref.return]
    Both b4 = IntersectionTargetEveryBound::nullableString;
  }

  // `NonNullOverrider.get` overrides `Wide.get`, so the check of its declaration compares them, and
  // a lambda is checked only against `NonNullOverrider.get`.
  interface NonNullOverrider extends Wide {
    @Override
    String get();
  }

  void overridden() {
    // :: error: [return]
    Object o1 = (NonNullOverrider & java.io.Serializable) () -> null;
    // :: error: [return]
    NonNullOverrider o2 = () -> null;
  }

  interface NonNullFunction {
    String apply(String s);
  }

  interface NullableFunction {
    @Nullable CharSequence apply(@Nullable String s);
  }

  static @PolyNull String id(@PolyNull String s) {
    return s;
  }

  void polymorphicQualifiers() {
    // The polymorphic qualifier is resolved separately for each bound's method.
    Object f = (NonNullFunction & NullableFunction) IntersectionTargetEveryBound::id;
  }

  static <T extends Wide & Narrow<@Nullable String>> void takeWideNarrow(T t) {}

  void inferredTarget() {
    // :: error: [methodref.return]
    takeWideNarrow(IntersectionTargetEveryBound::nullableString);
    takeWideNarrow(IntersectionTargetEveryBound::string);
  }
}
