// An owning collection field keeps its ownership, so it cannot be passed to an
// @OwningCollectionWithoutObligation parameter, just as it cannot be passed to an @OwningCollection
// parameter.

import java.io.Closeable;
import java.util.ArrayList;
import java.util.List;
import org.checkerframework.checker.collectionownership.qual.*;

class OwningFieldToOwningCollectionWithoutObligationParameter implements Closeable {
  List<Resource> items = new ArrayList<>();

  static void take(@OwningCollectionWithoutObligation List<Resource> list) {}

  OwningFieldToOwningCollectionWithoutObligationParameter() {
    // `items` is @OwningCollectionWithoutObligation in the constructor.
    // :: error: transfer.owningcollection.field.ownership
    take(items);
  }

  @Override
  @CollectionFieldDestructor("items")
  public void close() {
    for (Resource r : items) {
      r.close();
      r.flush();
    }
  }
}
