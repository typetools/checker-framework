// An override must preserve the ownership of resource collections: it must not borrow a parameter
// that the overridden method takes as @OwningCollection, and must not return an @OwningCollection
// where the overridden method returns a @NotOwningCollection.

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import org.checkerframework.checker.collectionownership.qual.*;

class CollectionOwnershipOverride {

  static void dispose(@OwningCollection Collection<Resource> c) {
    for (Resource r : c) {
      r.close();
      r.flush();
    }
  }

  static class Base {
    void take(@OwningCollection List<Resource> l) {
      dispose(l);
    }

    void borrow(@NotOwningCollection List<Resource> l) {}

    @NotOwningCollection
    List<Resource> peek(@NotOwningCollection List<Resource> l) {
      return l;
    }

    @OwningCollection
    List<Resource> make() {
      return new ArrayList<>();
    }
  }

  static class KeepsOwnership extends Base {
    @Override
    void take(@OwningCollection List<Resource> l) {
      dispose(l);
    }

    @Override
    @NotOwningCollection
    List<Resource> peek(@NotOwningCollection List<Resource> l) {
      return l;
    }
  }

  static class BorrowsOwnedParameter extends Base {
    @Override
    // :: error: owningcollection.override.param
    void take(@NotOwningCollection List<Resource> l) {}
  }

  // An unannotated parameter inherits @OwningCollection, so the override keeps ownership.
  static class InheritsOwnedParameter extends Base {
    @Override
    void take(List<Resource> l) {
      dispose(l);
    }
  }

  static class ReturnsOwnedWhereBorrowed extends Base {
    @Override
    @OwningCollection
    // :: error: owningcollection.override.return
    List<Resource> peek(@NotOwningCollection List<Resource> l) {
      List<Resource> fresh = new ArrayList<>();
      fresh.add(new Resource());
      return fresh;
    }
  }

  // CF subtyping checks already rejects the other two directions.
  static class SubtypingErrors extends Base {
    @Override
    // :: error: override.param
    void borrow(@OwningCollection List<Resource> l) {
      dispose(l);
    }

    @Override
    @NotOwningCollection
    // :: error: override.return
    List<Resource> make() {
      return new ArrayList<>();
    }
  }

  // A collection whose elements are not resources has nothing to own, so its overrides need no
  // collection ownership annotations.
  static class Names extends ArrayList<String> {
    @Override
    public boolean addAll(Collection<? extends String> c) {
      return super.addAll(c);
    }
  }
}
