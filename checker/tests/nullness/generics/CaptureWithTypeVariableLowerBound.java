// Test type argument inference when a lower bound of an inference variable is a captured type
// variable whose own lower bound is a type variable, such as the capture of `? super U`.  The
// Nullness Checker should not crash, and it should respect the qualifiers of `U`.

import org.checkerframework.checker.nullness.qual.NonNull;
import org.checkerframework.checker.nullness.qual.Nullable;

public class CaptureWithTypeVariableLowerBound {

  interface Sink<T extends @Nullable Object> {}

  static class Wrapper<T extends @Nullable Object> implements Sink<T> {
    Wrapper(Sink<T> sink) {}
  }

  static <T extends @Nullable Object> Sink<T> same(Sink<T> sink) {
    throw new Error();
  }

  static <T extends @Nullable Object> Sink<? super T> superOf(Sink<T> sink) {
    throw new Error();
  }

  static <T extends @Nullable Object> Sink<? super T[]> superOfArray(Sink<T> sink) {
    throw new Error();
  }

  static <T extends @Nullable Object> Sink<T> sameNullable(Sink<@Nullable T> sink) {
    throw new Error();
  }

  static <T extends @Nullable Object> Sink<? super T> superOfNullable(Sink<@Nullable T> sink) {
    throw new Error();
  }

  static <T extends @Nullable Object> Sink<T> sameNonNull(Sink<@NonNull T> sink) {
    throw new Error();
  }

  <U extends @Nullable Object> void diamond(Sink<? super U> sink) {
    Sink<? super U> s = new Wrapper<>(superOf(sink));
  }

  <U extends @Nullable Object> void methodCall(Sink<? super U> sink) {
    Sink<? super U> s = same(superOf(sink));
  }

  <U extends @Nullable Object> void array(Sink<U> sink) {
    Sink<? super U[]> s = same(superOfArray(sink));
  }

  // The qualifiers still matter.
  void qualifierMismatch(Sink<? super @Nullable String> nullable, Sink<? super String> nonNull) {
    Sink<? super String> ok = same(superOf(nullable));
    // :: error: [argument]
    Sink<? super @Nullable String> bad = same(superOf(nonNull));
  }

  <U extends Object> void nonNullBound(
      Sink<? super U> nonNull, Sink<? super @Nullable U> nullable) {
    Sink<? super U> ok1 = same(superOf(nonNull));
    Sink<? super @Nullable U> ok2 = same(superOf(nullable));
    Sink<? super U> ok3 = same(superOf(nullable));
    // :: error: [argument]
    Sink<? super @Nullable U> bad = same(superOf(nonNull));
  }

  <U extends @Nullable Object> void nullableBound(
      Sink<? super U> parametric, Sink<? super @Nullable U> nullable) {
    Sink<? super @Nullable U> ok1 = same(superOf(nullable));
    Sink<? super U> ok2 = same(superOf(nullable));
    // :: error: [argument]
    Sink<? super @Nullable U> bad = same(superOf(parametric));
  }

  <U extends @Nullable Object> void nonNullUse(
      Sink<? super @NonNull U> nonNull, Sink<? super U> parametric) {
    Sink<? super @NonNull U> ok1 = same(superOf(nonNull));
    Sink<? super @NonNull U> ok2 = same(superOf(parametric));
    // :: error: [argument]
    Sink<? super U> bad = same(superOf(nonNull));
  }

  <U extends Object> void arrayMismatch(Sink<U> sink) {
    // :: error: [argument]
    Sink<? super @Nullable U[]> badComponent = same(superOfArray(sink));
    // :: error: [argument]
    Sink<? super U @Nullable []> badArray = same(superOfArray(sink));
  }

  <U extends Object> void typeVariableArrayBound(Sink<? super U[]> nonNull) {
    Sink<? super U[]> ok = same(superOf(nonNull));
    // :: error: [argument]
    Sink<? super @Nullable U[]> badComponent = same(superOf(nonNull));
    // :: error: [argument]
    Sink<? super U @Nullable []> badArray = same(superOf(nonNull));
  }

  void declaredTypeArrayBound(Sink<? super String[]> nonNull) {
    Sink<? super String[]> ok = same(superOf(nonNull));
    // :: error: [argument]
    Sink<? super @Nullable String[]> badComponent = same(superOf(nonNull));
    // :: error: [argument]
    Sink<? super String @Nullable []> badArray = same(superOf(nonNull));
  }

  <U extends Object> void nested(Sink<? super U> nonNull, Sink<? super @Nullable U> nullable) {
    Sink<? super U> ok1 = same(superOf(superOf(nonNull)));
    Sink<? super U> ok2 = same(superOf(superOf(nullable)));
    Sink<? super @Nullable U> ok3 = same(superOf(superOf(nullable)));
    // :: error: [argument]
    Sink<? super @Nullable U> bad = same(superOf(superOf(nonNull)));
  }

  <U extends @Nullable Object> void nestedNullableBound(Sink<? super U> parametric) {
    Sink<? super U> ok = same(superOf(superOf(parametric)));
    // :: error: [argument]
    Sink<? super @Nullable U> bad = same(superOf(superOf(parametric)));
  }

  void nestedDeclaredType(Sink<? super String> nonNull, Sink<? super @Nullable String> nullable) {
    Sink<? super String> ok = same(superOf(superOf(nullable)));
    // :: error: [argument]
    Sink<? super @Nullable String> bad = same(superOf(superOf(nonNull)));
  }

  // The formal parameter type has a qualifier on `T`, so `T` has qualifier lower bounds.  They are
  // applied to the lower bound of the capture, which might have no primary annotation.
  <U extends @Nullable Object> void annotatedParameter(
      Sink<? super @Nullable U> nullable, Sink<? super U> parametric) {
    Sink<? super U> ok1 = superOfNullable(nullable);
    Sink<? super U> ok2 = sameNullable(superOf(nullable));
    // :: error: [argument]
    Sink<? super U> bad = superOfNullable(parametric);
  }

  void annotatedParameterDeclaredType(
      Sink<? super @Nullable String> nullable, Sink<? super @NonNull String> nonNull) {
    Sink<? super String> ok1 = sameNullable(superOf(nullable));
    Sink<? super String> ok2 = superOfNullable(nullable);
    // `nonNull` might be a `Sink<@Nullable Object>`.
    // :: error: [argument]
    Sink<? super @NonNull String> bad1 = sameNonNull(nonNull);
    // :: error: [argument]
    Sink<? super String> bad2 = superOfNullable(nonNull);
  }
}
