// A @NotOwningCollection return does not transfer the obligations of the returned collection's
// elements, even with -AnoLightweightOwnership.

import java.util.ArrayList;
import java.util.List;
import org.checkerframework.checker.collectionownership.qual.*;
import org.checkerframework.checker.mustcall.qual.*;

class NotOwningCollectionReturn {

  @InheritableMustCall("close")
  static class Res {
    void close() {}
  }

  @NotOwningCollection
  List<Res> makeNotOwning() {
    List<Res> xs = new ArrayList<>();
    // :: error: (unfulfilled.collection.obligations)
    xs.add(new Res());
    return xs;
  }

  @OwningCollection
  List<Res> makeOwning() {
    List<Res> xs = new ArrayList<>();
    xs.add(new Res());
    return xs;
  }
}
