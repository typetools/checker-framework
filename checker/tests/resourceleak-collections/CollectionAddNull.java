// Inserting a null literal into a resource collection inserts no resource, so it creates no
// obligation, and it is permitted even into a non-owning collection.

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import org.checkerframework.checker.collectionownership.qual.*;
import org.checkerframework.checker.mustcall.qual.MustCallUnknown;

class CollectionAddNull {

  static class Bag<E extends @MustCallUnknown Object> extends ArrayList<E> {
    // If `elements` is null, this method inserts nothing.
    @CreatesCollectionObligation
    void addMany(Collection<E> elements) {}
  }

  void addNullToNotOwning(List<Resource> notOwning) {
    notOwning.add(null);
  }

  void addNullToOwning() {
    List<Resource> owning = new ArrayList<>();
    owning.add(null);
  }

  // The cast gives the null literal a resource-collection type, but it still inserts no resource.
  void addManyCastNullToNotOwning(Bag<Resource> notOwning) {
    notOwning.addMany((Collection<Resource>) null);
  }
}
