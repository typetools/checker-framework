// Inference of purity for a functional interface method that a method reference implements, when a
// call through it guarantees some, but not all, of the purity that the referenced method's body
// assumes of its functional-interface argument.  `run` is @Pure, so its body assumes that `f` is
// side-effect-free and deterministic.  A call through `Runner.go` guarantees only what
// `Callback.get` promises:  side-effect-freedom.  So `run`'s determinism says nothing about such a
// call, but its side-effect-freedom does, and inference infers @SideEffectFree for `Runner.go`.

import org.checkerframework.checker.testchecker.ainfer.qual.AinferSibling1;
import org.checkerframework.dataflow.qual.Pure;
import org.checkerframework.dataflow.qual.SideEffectFree;
import org.checkerframework.framework.qual.EnsuresQualifierIf;

public class PurityInferenceMethodRefPartialCallback {

  Object obj;

  @FunctionalInterface
  interface Callback {
    @SideEffectFree
    int get();
  }

  @Pure
  static int run(Callback f) {
    return f.get();
  }

  interface Runner {
    int go(Callback f);
  }

  // A call through `Runner.go` does not guarantee that its argument is deterministic, which is
  // reported in every run.  The validation run cannot express an expected warning, so suppress it.
  @SuppressWarnings("purity.methodref.functional.parameter")
  void useRun() {
    Runner r = PurityInferenceMethodRefPartialCallback::run;
  }

  @SuppressWarnings("ainfertest")
  @EnsuresQualifierIf(expression = "#1", result = true, qualifier = AinferSibling1.class)
  boolean checkAinferSibling1(Object o) {
    return true;
  }

  // The call below unrefines the type of `obj` unless `Runner.go` is side-effect-free.
  @AinferSibling1 Object callRunner(Runner r, Callback f) {
    if (checkAinferSibling1(obj)) {
      r.go(f);
      // :: warning: [return]
      return obj;
    }
    return null;
  }
}
