// Inference of purity for a functional method whose parameter's type is a type variable of the
// method with an intersection bound, such as `<T extends Strict & Serializable> int run(T t)`.  An
// overrider of such a method can take the erasure of the bound, as in `int run(Strict t)`, and
// inferring a purity annotation would newly require that purity of the arguments at calls to the
// overrider, unless the functional method of the erasure already guarantees it.  Here,
// `Strict.get` is `@Pure`, so inference infers purity as usual.

import java.io.Serializable;
import org.checkerframework.checker.testchecker.ainfer.qual.AinferSibling1;
import org.checkerframework.dataflow.qual.Pure;
import org.checkerframework.framework.qual.EnsuresQualifierIf;

public class PurityInferenceIntersectionBoundErasure {

  Object obj;

  @FunctionalInterface
  interface Strict {
    @Pure
    int get();
  }

  interface Runner {
    <T extends Strict & Serializable> int run(T t);
  }

  @Pure
  static <T extends Strict & Serializable> int impl(T t) {
    return 1;
  }

  void methodRef() {
    Runner r = PurityInferenceIntersectionBoundErasure::impl;
  }

  @SuppressWarnings("ainfertest")
  @EnsuresQualifierIf(expression = "#1", result = true, qualifier = AinferSibling1.class)
  boolean checkAinferSibling1(Object o) {
    return true;
  }

  // The call below unrefines the type of `obj` unless inference makes `Runner.run`
  // side-effect-free.
  <T extends Strict & Serializable> @AinferSibling1 Object useRunner(Runner r, T t) {
    if (checkAinferSibling1(obj)) {
      r.run(t);
      // :: warning: [return]
      return obj;
    }
    return null;
  }
}
