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

  interface WideIn {
    Object get(@Nullable String s);
  }

  interface NarrowIn {
    String get(String s);
  }

  interface BothIn extends WideIn, NarrowIn {}

  static <T extends NarrowIn & WideIn> void takeNarrowWideIn(T t) {}

  // The functional method is `NarrowIn.get`, but a call through `WideIn.get` can pass null to the
  // lambda.  So the type of an implicitly typed lambda parameter is `@Nullable String`, whether the
  // other method is inherited by the target, by a bound of an intersection cast, or by a bound of
  // an inferred intersection target.
  void implicitlyTypedParameters() {
    BothIn b1 = s -> "";
    // :: error: [dereference.of.nullable]
    BothIn b2 = s -> s.trim();
    BothIn b3 = s -> s == null ? "" : s.trim();
    Object b4 = (BothIn & java.io.Serializable) s -> "";
    // :: error: [dereference.of.nullable]
    Object b5 = (BothIn & java.io.Serializable) s -> s.trim();
    Object b6 = (NarrowIn & WideIn) s -> "";
    // :: error: [dereference.of.nullable]
    Object b7 = (NarrowIn & WideIn) s -> s.trim();
    takeNarrowWideIn(s -> "");
    // :: error: [dereference.of.nullable]
    takeNarrowWideIn(s -> s.trim());
  }

  interface GenericNarrowIn<R> {
    R get(String s);
  }

  interface GenericBothIn<R> extends WideIn, GenericNarrowIn<R> {}

  static <R> R takeGenericBothIn(R r, GenericBothIn<R> f) {
    return r;
  }

  static <Q> Q identity(Q q) {
    return q;
  }

  // While type argument inference for `takeGenericBothIn` is running, it reads the type of `s`,
  // which at that time accounts only for `GenericNarrowIn.get`.  The final type of `s` also
  // accounts for `WideIn.get`.
  void parameterReadDuringInference() {
    // :: error: [dereference.of.nullable]
    takeGenericBothIn("", s -> identity(s.trim()));
    // :: error: [dereference.of.nullable]
    takeGenericBothIn("", s -> s.trim());
  }

  interface P<T> {
    T get();
  }

  interface NullableP extends P<@Nullable String> {
    @Override
    @Nullable String get();
  }

  interface NonNullP extends P<String> {}

  // `NullableP.get` overrides `P.get`, and the check of its declaration compares it with `P.get` as
  // a member of `NullableP`.  But no declaration check compares it with `P.get` as a member of
  // `NonNullP`, whose result is non-null, so the lambda is checked against that, too.
  void overriddenInOneBound() {
    // :: error: [return]
    Object p1 = (NullableP & NonNullP) () -> null;
    Object p2 = (NullableP & NonNullP) () -> "";
  }

  interface IntGetA {
    int get();
  }

  interface IntGetB {
    int get();
  }

  // The method reference is checked against `IntGetA.get` and `IntGetB.get`, but its receiver does
  // not depend on the method, so the error about its receiver is reported once.
  void boundReceiver(@Nullable String s) {
    // :: error: [methodref.receiver.bound]
    Object o = (IntGetA & IntGetB) s::length;
  }
}
