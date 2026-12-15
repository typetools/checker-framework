// Inference of purity for a functional method whose parameter's type is a type variable of its
// class.  An overrider of such a method could specialize the type variable to a functional
// interface, and inferring a purity annotation would then newly require that purity of the
// arguments at calls to the overrider; so inference usually does not infer one.  But if the type
// variable's bound is a final class that does not hold code, such as String, then the type variable
// can stand only for that class, and inference infers purity as usual.

import org.checkerframework.checker.testchecker.ainfer.qual.AinferSibling1;
import org.checkerframework.framework.qual.EnsuresQualifierIf;

public class PurityInferenceFinalTypeVariableBound {

  Object obj;

  interface FinalBound<T extends String> {
    String apply(T x);
  }

  void lambda() {
    FinalBound<String> f = s -> "ok";
  }

  @SuppressWarnings("ainfertest")
  @EnsuresQualifierIf(expression = "#1", result = true, qualifier = AinferSibling1.class)
  boolean checkAinferSibling1(Object o) {
    return true;
  }

  // The call below unrefines the type of `obj` unless inference makes `FinalBound.apply`
  // side-effect-free.
  @AinferSibling1 Object useFinalBound(FinalBound<String> f) {
    if (checkAinferSibling1(obj)) {
      f.apply("");
      // :: warning: [return]
      return obj;
    }
    return null;
  }
}
