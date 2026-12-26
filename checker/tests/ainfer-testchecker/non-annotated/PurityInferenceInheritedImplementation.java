// Inference of purity for an interface method that a class implements with a method that it
// inherits from its superclass.  `Impl` inherits `Base.get`, which implements `Getter.get` in
// `Impl` even though `Base.get` does not override `Getter.get`.  `Base.get` is impure, so inference
// must not infer @Pure for `Getter.get` from the pure lambda.  Otherwise, the validation run would
// report purity.inherited.

public class PurityInferenceInheritedImplementation {

  interface Getter {
    int get();
  }

  static class Base {
    int count;

    public int get() {
      return count++;
    }
  }

  static class Impl extends Base implements Getter {}

  void lambda() {
    Getter g = () -> 1;
  }
}
