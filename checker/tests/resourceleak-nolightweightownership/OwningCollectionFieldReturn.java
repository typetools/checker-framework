// An owning collection field keeps its ownership, so a method cannot return it as an owning
// collection, even with -AnoLightweightOwnership.

import java.io.Closeable;
import java.util.ArrayList;
import java.util.List;
import org.checkerframework.checker.collectionownership.qual.*;
import org.checkerframework.checker.mustcall.qual.*;

@InheritableMustCall("close")
class OwningCollectionFieldReturn implements Closeable {

  @InheritableMustCall("close")
  static class Res {
    void close() {}
  }

  final List<Res> resources = new ArrayList<>();

  List<Res> getOwning() {
    // :: error: (return.owningcollection.field.ownership)
    return resources;
  }

  @NotOwningCollection
  List<Res> getNotOwning() {
    return resources;
  }

  @Override
  @CollectionFieldDestructor("resources")
  public void close() {
    for (Res r : resources) {
      r.close();
    }
  }
}
