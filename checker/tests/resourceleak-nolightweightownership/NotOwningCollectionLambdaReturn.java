// The return of a lambda whose function type returns @NotOwningCollection does not transfer the
// obligations of the returned collection's elements, even with -AnoLightweightOwnership.

import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;
import org.checkerframework.checker.collectionownership.qual.*;
import org.checkerframework.checker.mustcall.qual.*;

class NotOwningCollectionLambdaReturn {

  @InheritableMustCall("close")
  static class Res {
    void close() {}
  }

  interface NotOwningMaker {
    @NotOwningCollection
    List<Res> make();
  }

  interface OwningMaker {
    @OwningCollection
    List<Res> make();
  }

  void lambdas() {
    NotOwningMaker notOwning =
        () -> {
          List<Res> xs = new ArrayList<>();
          // :: error: (unfulfilled.collection.obligations)
          xs.add(new Res());
          return xs;
        };
    OwningMaker owning =
        () -> {
          List<Res> xs = new ArrayList<>();
          xs.add(new Res());
          return xs;
        };
    Supplier<@NotOwningCollection List<Res>> notOwningSupplier =
        () -> {
          List<Res> xs = new ArrayList<>();
          // :: error: (unfulfilled.collection.obligations)
          xs.add(new Res());
          return xs;
        };
  }
}
