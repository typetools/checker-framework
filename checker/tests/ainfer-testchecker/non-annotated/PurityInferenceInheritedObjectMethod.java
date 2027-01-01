// Inference of purity for an interface method that a class implements with a method that it
// inherits from Object.  `Impl` inherits `Object.toString`, which is not @Deterministic, so
// inference must not infer @Pure for `HasToString.toString` from the pure `PureImpl.toString`.
// Otherwise, the validation run would report purity.inherited.

public class PurityInferenceInheritedObjectMethod {

  interface HasToString {
    String toString();
  }

  static class Impl implements HasToString {}

  static class PureImpl implements HasToString {
    public String toString() {
      return "";
    }
  }
}
