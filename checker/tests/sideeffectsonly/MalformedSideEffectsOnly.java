import org.checkerframework.dataflow.qual.Deterministic;
import org.checkerframework.dataflow.qual.Pure;
import org.checkerframework.dataflow.qual.SideEffectFree;
import org.checkerframework.dataflow.qual.SideEffectsOnly;

public class MalformedSideEffectsOnly {

  // An unparseable @SideEffectsOnly expression is reported as an error, not a crash.  Two checks
  // detect it -- checking the annotation itself, and parsing the expression in order to check the
  // method body against it -- but they issue the same message, so it is reported only once.
  @SideEffectsOnly("#1.noSuchMethod()")
  // :: error: (flowexpr.parse.error.sideeffectsonly)
  void method(Object o) {}

  // A parse error whose message key is not `flowexpr.parse.error` is also reported as an error,
  // not a crash.
  @SideEffectsOnly("#2")
  // :: error: (flowexpr.parse.index.too.big)
  void tooFewParameters(Object o) {}

  // An expression that may denote a different value each time it is evaluated is rejected at the
  // declaration.  Two evaluations of `#1.getList()` are treated as unrelated, so nothing that the
  // body modifies would ever be recognized as the listed expression, not even the syntactically
  // identical `h.getList()`.
  @SideEffectsOnly("#1.getList()")
  // :: error: (purity.impure.sideeffectsonly)
  void nondeterministicExpression(Holder h) {
    h.getList().add("x");
  }

  // An array access is deterministic only if its index is deterministic too.
  @SideEffectsOnly("#1.lists[#1.size()]")
  // :: error: (purity.impure.sideeffectsonly)
  void nondeterministicIndex(Holder h) {}

  // A field access, an array access, and a formal parameter are all deterministic.
  @SideEffectsOnly("#1.lists[0]")
  void deterministicExpression(Holder h) {
    h.lists[0].add("x");
  }

  // A `@Pure` method returns the same value every time it is called with the same arguments, so a
  // call to one is deterministic when its receiver and its arguments are.
  @SideEffectsOnly("#1.getPureList()")
  void deterministicPureCall(Holder h) {
    h.getPureList().add("x");
  }

  // A `@Pure` call is deterministic enough to serve as an array index, too.
  @SideEffectsOnly("#1.lists[#1.pureSize()]")
  void deterministicPureIndex(Holder h) {
    h.lists[h.pureSize()].add("x");
  }

  // A `@Pure` call is satisfiable at a call site as well as in a body:  the callee's expression,
  // view-adapted to the call site, is the caller's.
  @SideEffectsOnly("#1.getPureList()")
  void callsDeterministicPureCallee(Holder h) {
    deterministicPureCall(h);
  }

  @SideEffectsOnly("#1.lists[0]")
  void callsDeterministicPureCalleeNotOk(Holder h) {
    // :: error: (purity.incorrect.sideeffectsonly)
    deterministicPureCall(h);
  }

  // `getPureAt` is `@Pure`, but its argument may differ between two evaluations.
  @SideEffectsOnly("#1.getPureAt(#1.size())")
  // :: error: (purity.impure.sideeffectsonly)
  void nondeterministicPureCallArgument(Holder h) {}

  // `@SideEffectFree` alone is not enough:  a method that is not `@Deterministic` may return a
  // different object each time it is called.
  @SideEffectsOnly("#1.getSideEffectFreeList()")
  // :: error: (purity.impure.sideeffectsonly)
  void nondeterministicSideEffectFreeCall(Holder h) {}

  // `@Deterministic` alone is not enough either:  a method that is not `@SideEffectFree` changes
  // the environment, so a later call to it may return a different object.
  @SideEffectsOnly("#1.getDeterministicList()")
  // :: error: (purity.impure.sideeffectsonly)
  void sideEffectingDeterministicCall(Holder h) {}

  // An operation on primitives whose operands are deterministic is deterministic, so it can serve
  // as an array index or as an argument.
  @SideEffectsOnly("#1.lists[#2 + 1]")
  void deterministicOperationIndex(Holder h, int i) {
    h.lists[i + 1].add("x");
  }

  // The type of an array index must be int, after unboxing and unary numeric promotion.
  @SideEffectsOnly("#1.lists[#2 + 1L]")
  // :: error: (flowexpr.parse.error.sideeffectsonly)
  void longIndex(Holder h, int i) {}

  @SideEffectsOnly("#1.lists[#2]")
  // :: error: (flowexpr.parse.error.sideeffectsonly)
  void stringIndex(Holder h, String s) {}

  @SideEffectsOnly("#1.lists[#2]")
  void charIndex(Holder h, char c) {
    h.lists[c].add("x");
  }

  @SideEffectsOnly("#1.lists[#2]")
  void boxedIndex(Holder h, Integer i) {
    h.lists[i].add("x");
  }

  @SideEffectsOnly("#1.getPureAt(-#2)")
  void deterministicOperationArgument(Holder h, int i) {
    h.getPureAt(-i).add("x");
  }

  @SideEffectsOnly("#1.getPureAtLong(#2 + 1)")
  void longOperationArgument(Holder h, long i) {
    h.getPureAtLong(i + 1).add("x");
  }

  // The callee's `#2 + 1` is a long operation, but this method's is an int operation, which might
  // overflow.
  @SideEffectsOnly("#1.getPureAtLong(#2 + 1)")
  void callsLongOperationArgument(Holder h, int i) {
    // :: error: (purity.incorrect.sideeffectsonly)
    longOperationArgument(h, i);
  }

  @SideEffectsOnly("#1.getPureAtLong(#2 + 1)")
  void callsLongOperationArgumentOk(Holder h, long i) {
    longOperationArgument(h, i);
  }

  @SideEffectsOnly("#1.getPureAtLong(-#2)")
  void longUnaryOperationArgument(Holder h, long i) {
    h.getPureAtLong(-i).add("x");
  }

  // The callee's `-#2` is a long operation, but this method's is an int operation.
  @SideEffectsOnly("#1.getPureAtLong(-#2)")
  void callsLongUnaryOperationArgument(Holder h, int i) {
    // :: error: (purity.incorrect.sideeffectsonly)
    longUnaryOperationArgument(h, i);
  }

  // An operation is deterministic only if its operands are deterministic too.
  @SideEffectsOnly("#1.lists[#1.size() + 1]")
  // :: error: (purity.impure.sideeffectsonly)
  void nondeterministicOperand(Holder h) {}

  // A string concatenation creates a new object each time it is evaluated.
  @SideEffectsOnly("#1.getPureFor(#2 + \"x\")")
  // :: error: (purity.impure.sideeffectsonly)
  void stringConcatenationArgument(Holder h, String s) {}

  // Passing a primitive to a parameter of reference type boxes it, which can create a new object
  // at each evaluation.
  @SideEffectsOnly("#1.getPureForObject(#2 + 1)")
  // :: error: (purity.impure.sideeffectsonly)
  void boxedOperationArgument(Holder h, double d) {}

  @SideEffectsOnly("#1.getPureForObject(-#2)")
  // :: error: (purity.impure.sideeffectsonly)
  void boxedUnaryOperationArgument(Holder h, double d) {}

  @SideEffectsOnly("#1.getPureForObject(#2)")
  // :: error: (purity.impure.sideeffectsonly)
  void boxedArgument(Holder h, int i) {}

  @SideEffectsOnly("#1.getPureForObject(#2)")
  void referenceArgument(Holder h, String s) {
    h.getPureForObject(s).add("x");
  }

  // An operation denotes no location that a method could modify, so it cannot be the whole
  // expression.
  @SideEffectsOnly("#1 + 1")
  // :: error: (purity.impure.sideeffectsonly)
  void operationAsWholeExpression(int i) {}

  static class Holder {
    java.util.List<String>[] lists;

    java.util.List<String> getList() {
      throw new Error("not called");
    }

    @Pure
    java.util.List<String> getPureList() {
      throw new Error("not called");
    }

    @Pure
    java.util.List<String> getPureAt(int i) {
      throw new Error("not called");
    }

    @Pure
    java.util.List<String> getPureAtLong(long i) {
      throw new Error("not called");
    }

    @Pure
    java.util.List<String> getPureFor(String s) {
      throw new Error("not called");
    }

    @Pure
    java.util.List<String> getPureForObject(Object o) {
      throw new Error("not called");
    }

    @SideEffectFree
    java.util.List<String> getSideEffectFreeList() {
      throw new Error("not called");
    }

    @Deterministic
    java.util.List<String> getDeterministicList() {
      throw new Error("not called");
    }

    @Pure
    int pureSize() {
      return 0;
    }

    int size() {
      return 0;
    }
  }
}
