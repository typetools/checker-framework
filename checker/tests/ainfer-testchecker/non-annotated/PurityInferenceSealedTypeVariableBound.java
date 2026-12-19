// Inference of purity for a functional method whose parameter's type is a type variable of its
// class.  An overrider of such a method could specialize the type variable to a functional
// interface, and inferring a purity annotation would then newly require that purity of the
// arguments at calls to the overrider; so inference usually does not infer one.  But if the erasure
// of the type variable's bound is a sealed interface none of whose subtypes is a functional
// interface, then the type variable cannot stand for a functional interface, and inference infers
// purity as usual.  See also PurityInferenceFinalTypeVariableBound.java.

import org.checkerframework.checker.testchecker.ainfer.qual.AinferSibling1;
import org.checkerframework.framework.qual.EnsuresQualifierIf;

public class PurityInferenceSealedTypeVariableBound {

  Object obj;

  // A sealed interface whose permitted subtypes are a class and a sealed interface that permits
  // only a class.
  sealed interface Closed permits Only, ClosedSub {}

  static final class Only implements Closed {}

  sealed interface ClosedSub extends Closed permits OnlySub {}

  static final class OnlySub implements ClosedSub {}

  interface SealedBound<T extends Closed> {
    int apply(T x);
  }

  void lambda() {
    SealedBound<Only> s = v -> 1;
  }

  @SuppressWarnings("ainfertest")
  @EnsuresQualifierIf(expression = "#1", result = true, qualifier = AinferSibling1.class)
  boolean checkAinferSibling1(Object o) {
    return true;
  }

  // The call below unrefines the type of `obj` unless inference makes `SealedBound.apply`
  // side-effect-free.
  @AinferSibling1 Object useSealedBound(SealedBound<Only> s) {
    if (checkAinferSibling1(obj)) {
      s.apply(new Only());
      // :: warning: [return]
      return obj;
    }
    return null;
  }
}
