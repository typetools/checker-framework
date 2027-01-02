// @below-java21-jdk-skip-test

// A record pattern invokes accessors, whose side effects might make a collection empty.

import java.util.List;
import org.checkerframework.checker.nonempty.qual.NonEmpty;
import org.checkerframework.checker.nonempty.qual.RequiresNonEmpty;
import org.checkerframework.dataflow.qual.SideEffectFree;

public class RecordPatternAccessorSideEffects {

  // `items()` is not side-effect-free.  It is invoked before the other accessors.
  record ClearingFirst(List<String> items, int viaPrecondition, int viaReceiver) {
    @Override
    public List<String> items() {
      items.clear();
      return items;
    }

    @Override
    @SideEffectFree
    @RequiresNonEmpty("this")
    public int viaPrecondition() {
      return viaPrecondition;
    }

    @Override
    @SideEffectFree
    public int viaReceiver(@NonEmpty ClearingFirst this) {
      return viaReceiver;
    }
  }

  // `items()` is not side-effect-free.  It is invoked after the other accessors.
  record ClearingLast(int viaPrecondition, int viaReceiver, List<String> items) {
    @Override
    @SideEffectFree
    @RequiresNonEmpty("this")
    public int viaPrecondition() {
      return viaPrecondition;
    }

    @Override
    @SideEffectFree
    public int viaReceiver(@NonEmpty ClearingLast this) {
      return viaReceiver;
    }

    @Override
    public List<String> items() {
      items.clear();
      return items;
    }
  }

  @RequiresNonEmpty("#1")
  void explicitPrecondition(ClearingFirst r) {
    r.items();
    // :: error: [contracts.precondition]
    r.viaPrecondition();
  }

  @RequiresNonEmpty("#1")
  void explicitReceiver(ClearingFirst r) {
    r.items();
    // :: error: [method.invocation]
    r.viaReceiver();
  }

  @RequiresNonEmpty("#1")
  void refinementIsInvalidated(ClearingFirst r) {
    // :: error: [contracts.precondition] :: error: [method.invocation]
    if (r instanceof ClearingFirst(var a, var b, var c)) {}
  }

  @RequiresNonEmpty("#1")
  void refinementIsInvalidatedSwitch(ClearingFirst r) {
    switch (r) {
      // :: error: [contracts.precondition] :: error: [method.invocation]
      case ClearingFirst(var a, var b, var c) -> {}
    }
  }

  // As for an explicit invocation, a side effect does not change a declared type.
  void declaredTypeIsNotInvalidated(@NonEmpty ClearingFirst r) {
    r.items();
    r.viaPrecondition();
    r.viaReceiver();
    if (r instanceof ClearingFirst(var a, var b, var c)) {}
  }

  @RequiresNonEmpty("#1")
  void noEarlierSideEffect(ClearingLast r) {
    if (r instanceof ClearingLast(var a, var b, var c)) {}
  }

  record ReceiverOnly(int viaReceiver) {
    @Override
    @SideEffectFree
    public int viaReceiver(@NonEmpty ReceiverOnly this) {
      return viaReceiver;
    }
  }

  record Outer(@NonEmpty ReceiverOnly inner) {}

  record OuterImpureInner(@NonEmpty ReceiverOnly inner) {
    @Override
    public @NonEmpty ReceiverOnly inner() {
      System.out.println("inner() is not side-effect-free");
      return inner;
    }
  }

  record OuterImpureLast(@NonEmpty ReceiverOnly inner, int n) {
    @Override
    public int n() {
      System.out.println("n() is not side-effect-free");
      return n;
    }
  }

  void nestedReceiver(Object o) {
    if (o instanceof Outer(ReceiverOnly(var a))) {}
    // The side effects of `inner()` precede its return.
    if (o instanceof OuterImpureInner(ReceiverOnly(var a))) {}
    // `n()` might be invoked after `inner()` and before `viaReceiver()`.
    // :: error: [method.invocation]
    if (o instanceof OuterImpureLast(ReceiverOnly(var a), var n)) {}
  }

  record ListFirst(@NonEmpty List<String> xs, int n) {
    @Override
    public int n() {
      xs.clear();
      return n;
    }
  }

  record ListLast(int n, @NonEmpty List<String> xs) {
    @Override
    public int n() {
      System.out.println("n() is not side-effect-free");
      return n;
    }
  }

  void bindings(Object o) {
    if (o instanceof ListFirst(var xs, var n)) {
      // `n()` is invoked after `xs()`.
      // :: error: [assignment]
      @NonEmpty List<String> ne = xs;
    }
    if (o instanceof ListLast(var n, var xs)) {
      // `n()` is invoked before `xs()`.
      @NonEmpty List<String> ne = xs;
    }
  }

  record Inner(@NonEmpty List<String> xs) {}

  record InnerOuter(Inner inner) {
    @Override
    public Inner inner() {
      System.out.println("inner() is not side-effect-free");
      return inner;
    }
  }

  record Impure(int n) {
    @Override
    public int n() {
      System.out.println("n() is not side-effect-free");
      return n;
    }
  }

  record InnerThenImpure(Inner inner, Impure impure) {}

  record ImpureThenInner(Impure impure, Inner inner) {}

  record ImpureThenList(Impure impure, @NonEmpty List<String> xs) {}

  void nestedBindings(Object o) {
    if (o instanceof InnerOuter(Inner(var xs))) {
      // `inner()` is invoked before `xs()`.
      @NonEmpty List<String> ne = xs;
    }
    if (o instanceof InnerThenImpure(Inner(var xs), Impure(var n))) {
      // `n()` is invoked after `xs()`.
      // :: error: [assignment]
      @NonEmpty List<String> ne = xs;
    }
    if (o instanceof ImpureThenInner(Impure(var n), Inner(var xs))) {
      // `n()` is invoked before `xs()`.
      @NonEmpty List<String> ne = xs;
    }
    if (o instanceof ImpureThenList(Impure(var n), var xs)) {
      // A Java compiler can invoke `xs()` before it matches the nested record pattern.
      // :: error: [assignment]
      @NonEmpty List<String> ne = xs;
    }
  }
}
