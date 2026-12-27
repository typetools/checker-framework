// Inference of purity from a lambda whose body has a try-with-resources statement, which implicitly
// calls the resource's `close()` method.  A pure lambda of each interface's type makes inference
// infer @Pure for that interface's method.  If inference ignored the side effect of `close()`, then
// it would infer that the methods are side-effect-free, and the validation run would report
// purity.call.

public class PurityInferenceTryWithResources {

  int count;

  class Resource implements AutoCloseable {
    @Override
    public void close() {
      count++;
    }
  }

  interface A {
    String get();
  }

  interface B {
    Object get();
  }

  void lambdas(Resource r) {
    A a = () -> "";
    B b = () -> "";
    Object o =
        (A & B)
            () -> {
              try (r) {}
              return "";
            };
  }
}
