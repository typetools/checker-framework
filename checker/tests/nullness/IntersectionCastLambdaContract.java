// A lambda that is cast to an intersection type implements the functional method of every bound,
// so it must satisfy the contract of each of them, not just of the one that javac chooses.

import java.io.Serializable;
import org.checkerframework.checker.nullness.qual.Nullable;
import org.checkerframework.dataflow.qual.SideEffectFree;

public class IntersectionCastLambdaContract {

  interface Wide {
    Object get();
  }

  interface Narrow<T extends @Nullable Object> {
    T get();
  }

  interface WideSink {
    void accept(@Nullable String s);
  }

  // The bound of `T` makes the erasure of `accept` the same as that of `WideSink.accept`.  javac
  // might otherwise reject an intersection of the two as having multiple abstract methods.
  interface NarrowSink<T extends @Nullable String> {
    void accept(T s);
  }

  void returns() {
    // :: error: [return]
    Object o1 = (Wide & Narrow<@Nullable String>) () -> null;
    // :: error: [return]
    Object o2 = (Narrow<@Nullable String> & Wide) () -> null;
    Object o3 =
        (Wide & Narrow<@Nullable String>)
            () -> {
              // :: error: [return]
              return null;
            };
    Object o4 = (Wide & Narrow<@Nullable String>) () -> "ok";
    Object o5 = (Serializable & Wide & Narrow<String>) () -> "ok";
    // :: error: [return]
    Object o6 = (Wide & Narrow<String>) () -> null;
  }

  interface Reset {
    void reset();
  }

  interface Defaults extends Reset {
    default void reset() {}
  }

  // Not a functional interface on its own:  it also inherits the abstract `reset`.
  interface WideReset extends Reset {
    Object get();
  }

  interface Applier extends Reset {
    default void reset() {}

    String apply(String x);
  }

  // A method that a default method of a bound implements does not run the lambda, so it imposes no
  // contract.  A bound that is not a functional interface on its own still imposes the contract of
  // its method that the lambda implements.
  void defaultMethods() {
    Object o1 = (Applier & Reset) x -> x;
    Object o2 = (Applier & Reset) (String x) -> x;
    // :: error: [return]
    Object o3 = (Narrow<@Nullable String> & WideReset & Defaults) () -> null;
    Object o4 = (Narrow<@Nullable String> & WideReset & Defaults) () -> "ok";
  }

  interface NullableNarrowReset extends Narrow<@Nullable String>, Reset {}

  interface NonNullNarrow extends Narrow<String> {}

  // Both bounds inherit `Narrow.get`, with different type arguments.  A call through
  // `NonNullNarrow` must return a non-null value, whichever bound's method javac chooses.
  void sameMethodThroughTwoBounds() {
    // :: error: [return]
    Object o1 = (NullableNarrowReset & NonNullNarrow & Defaults) () -> null;
    // :: error: [return]
    Object o2 = (NonNullNarrow & NullableNarrowReset & Defaults) () -> null;
    Object o3 = (NullableNarrowReset & NonNullNarrow & Defaults) () -> "ok";
    Object o4 = (NonNullNarrow & NullableNarrowReset & Defaults) () -> "ok";
  }

  static @Nullable String nullable() {
    return null;
  }

  static String nonNull() {
    return "";
  }

  // A method reference must satisfy the contract of each bound's method too.
  void methodReferences() {
    // :: error: [methodref.return]
    Object o1 = (Wide & Narrow<@Nullable String>) IntersectionCastLambdaContract::nullable;
    // :: error: [methodref.return]
    Object o2 = (Narrow<@Nullable String> & Wide) IntersectionCastLambdaContract::nullable;
    Object o3 = (Wide & Narrow<@Nullable String>) IntersectionCastLambdaContract::nonNull;
    Object o4 = (Narrow<@Nullable String> & Wide) IntersectionCastLambdaContract::nonNull;
  }

  // Both bounds inherit `Narrow.get`, with different type arguments.  A call through
  // `NonNullNarrow` must return a non-null value, whichever bound's method javac chooses.
  void methodReferencesSameMethodThroughTwoBounds() {
    Object o1 =
        // :: error: [methodref.return]
        (NullableNarrowReset & NonNullNarrow & Defaults) IntersectionCastLambdaContract::nullable;
    Object o2 =
        // :: error: [methodref.return]
        (NonNullNarrow & NullableNarrowReset & Defaults) IntersectionCastLambdaContract::nullable;
    Object o3 =
        (NullableNarrowReset & NonNullNarrow & Defaults) IntersectionCastLambdaContract::nonNull;
    Object o4 =
        (NonNullNarrow & NullableNarrowReset & Defaults) IntersectionCastLambdaContract::nonNull;
  }

  interface IntGet {
    int get();
  }

  interface OtherIntGet {
    int get();
  }

  // The method reference is checked against the method of each bound.  The receiver error does not
  // depend on the method, so it is reported once.
  void methodReferenceReceiver(@Nullable String nullable, String nonNull) {
    // :: error: [methodref.receiver.bound]
    Object o1 = (IntGet & OtherIntGet) nullable::length;
    Object o2 = (IntGet & OtherIntGet) nonNull::length;
  }

  // The receiver error depends on the checker, so a suppression that names another checker of the
  // same compound checker does not suppress it.
  // :: warning: [unneeded.suppression]
  @SuppressWarnings("keyfor")
  void methodReferenceReceiverSuppressOtherChecker(@Nullable String nullable) {
    // :: error: [methodref.receiver.bound]
    Object o1 = (IntGet & OtherIntGet) nullable::length;
    // :: error: [methodref.receiver.bound]
    IntGet o2 = nullable::length;
  }

  @SuppressWarnings("nullness")
  void methodReferenceReceiverSuppressNullness(@Nullable String nullable) {
    Object o1 = (IntGet & OtherIntGet) nullable::length;
  }

  interface SideEffectFreeNarrow<T extends @Nullable Object> {
    @SideEffectFree
    T get();
  }

  interface NullableSideEffectFreeNarrow extends SideEffectFreeNarrow<@Nullable String> {}

  interface NonNullSideEffectFreeNarrow extends SideEffectFreeNarrow<String> {}

  static int counter;

  static String nonNullImpure() {
    counter++;
    return "";
  }

  // Both bounds inherit `SideEffectFreeNarrow.get`, with different type arguments, and the method
  // reference is checked against the method as a member of each bound.  The missing purity is a
  // property of the method, not of the bound, so it is reported once.
  void methodReferencePuritySameMethodThroughTwoBounds() {
    Object o1 =
        (NullableSideEffectFreeNarrow & NonNullSideEffectFreeNarrow)
            // :: error: [purity.methodref]
            IntersectionCastLambdaContract::nonNullImpure;
    Object o2 =
        (NonNullSideEffectFreeNarrow & NullableSideEffectFreeNarrow)
            // :: error: [purity.methodref]
            IntersectionCastLambdaContract::nonNullImpure;
  }

  void parameters() {
    // :: error: [lambda.param]
    Object o1 = (WideSink & NarrowSink<String>) (String s) -> {};
    Object o2 = (WideSink & NarrowSink<String>) (@Nullable String s) -> {};
    // An implicitly typed parameter accepts the argument of every bound's functional method.
    Object o3 = (WideSink & NarrowSink<String>) s -> {};
    Object o4 = (NarrowSink<String> & WideSink) s -> {};
    Object o5 =
        (WideSink & NarrowSink<String>)
            s -> {
              // :: error: [dereference.of.nullable]
              s.length();
            };
    Object o6 =
        (NarrowSink<String> & WideSink)
            s -> {
              // :: error: [dereference.of.nullable]
              s.length();
            };
    Object o7 =
        (WideSink & NarrowSink<String>)
            s -> {
              if (s != null) {
                s.length();
              }
            };
  }

  interface Box<E extends @Nullable Object> {}

  interface SubBox<E extends @Nullable Object> extends Box<E> {}

  interface WideApply<T extends @Nullable Object> {
    Box<T> apply(T x);
  }

  interface NarrowApply<T extends @Nullable Object> {
    SubBox<T> apply(@Nullable T x);
  }

  interface BothApply<T extends @Nullable Object> extends WideApply<T>, NarrowApply<T> {}

  // The functional method is `NarrowApply.apply`, whose return type is more specific.  The object
  // that the lambda evaluates to has one instantiation of `BothApply`, so `WideApply.apply` and
  // `NarrowApply.apply` are members of the same ground type, `BothApply<String>`.
  void methodsOfOneBound(SubBox<String> nonNullResult, SubBox<@Nullable String> nullableResult) {
    Object o1 = (Serializable & BothApply<? super String>) (@Nullable String x) -> nonNullResult;
    // :: error: [return]
    Object o2 = (Serializable & BothApply<? super String>) (@Nullable String x) -> nullableResult;
    BothApply<? super String> b1 = (@Nullable String x) -> nonNullResult;
  }
}
