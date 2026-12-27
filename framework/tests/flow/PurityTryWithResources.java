// Test that purity checking accounts for the implicit call to `close()` at the end of a
// try-with-resources statement.

import org.checkerframework.dataflow.qual.Deterministic;
import org.checkerframework.dataflow.qual.SideEffectFree;

public class PurityTryWithResources {

  static int count = 0;

  static class ImpureResource implements AutoCloseable {
    @SideEffectFree
    ImpureResource() {}

    @Override
    public void close() {
      count++;
    }
  }

  static class FreeResource implements AutoCloseable {
    @SideEffectFree
    FreeResource() {}

    @Override
    @SideEffectFree
    public void close() {}
  }

  /** Inherits {@code close()}, and thus its purity. */
  static class FreeSubResource extends FreeResource {
    @SideEffectFree
    FreeSubResource() {}
  }

  interface Plain {
    String get();
  }

  interface Free {
    @SideEffectFree
    Object get();
  }

  // Methods

  @SideEffectFree
  void impureVariable() {
    // :: error: [purity.call]
    try (ImpureResource r = new ImpureResource()) {}
  }

  @SideEffectFree
  void impureExpression(ImpureResource r) {
    // :: error: [purity.call]
    try (r) {}
  }

  @SideEffectFree
  <T extends ImpureResource> void impureTypeVariable(T r) {
    // :: error: [purity.call]
    try (r) {}
  }

  @SideEffectFree
  void secondResourceIsImpure(FreeResource r1, ImpureResource r2) {
    try (r1;
        // :: error: [purity.call]
        r2) {}
  }

  @SideEffectFree
  void free(FreeResource r1, FreeSubResource r2) {
    try (r1;
        r2;
        FreeResource r3 = new FreeResource()) {}
  }

  // `close()` returns no value, so calling it does not make a method nondeterministic.
  @Deterministic
  int deterministic(ImpureResource r) {
    try (r) {}
    return 0;
  }

  void unannotated(ImpureResource r) {
    try (r) {}
  }

  // Lambdas

  void lambdas(ImpureResource impure, FreeResource free) {
    Free f1 =
        () -> {
          // :: error: [purity.call]
          try (impure) {}
          return "";
        };
    Free f2 =
        (Plain & Free)
            () -> {
              // :: error: [purity.call]
              try (impure) {}
              return "";
            };
    Free f3 =
        (Plain & Free)
            () -> {
              try (free) {}
              return "";
            };
    Plain p =
        () -> {
          try (impure) {}
          return "";
        };
  }
}
