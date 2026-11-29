// Tests:
//  - a @NotOwning parameter cannot be reassigned to an owning value, so inserting it into a
//    @NotOwningCollection is not an error;
//  - assigning a collection to an `@Owning @NotOwningCollection` field transfers only the
//    collection's own obligation, not the obligations of its elements.

import java.util.ArrayList;
import java.util.List;
import org.checkerframework.checker.calledmethods.qual.*;
import org.checkerframework.checker.collectionownership.qual.*;
import org.checkerframework.checker.mustcall.qual.*;

class CollectionOwnershipReviewFixes4 {

  void okNocAddNotOwningParam(
      @NotOwningCollection List<Resource> list, @NotOwning Resource resource) {
    list.add(resource);
  }

  void errNocAddReassignedNotOwningParam(
      @NotOwningCollection List<Resource> list, @NotOwning Resource resource) {
    // The Must Call Checker forbids assigning a resource to the parameter.
    // :: error: (assignment)
    resource = new Resource();
    list.add(resource);
    resource.close();
    resource.flush();
  }

  @InheritableMustCall("shutdown")
  static class ShutdownList<E extends @MustCallUnknown Object> extends ArrayList<E> {
    void shutdown() {}
  }

  static @OwningCollection ShutdownList<Resource> make() {
    ShutdownList<Resource> list = new ShutdownList<>();
    list.add(new Resource());
    return list;
  }

  @InheritableMustCall("close")
  static class Holder {
    final @Owning @NotOwningCollection ShutdownList<Resource> bag;

    Holder() {
      // The field takes the collection's own obligation, but not its elements' obligations.
      // :: error: (unfulfilled.collection.obligations)
      ShutdownList<Resource> list = make();
      bag = list;
    }

    @EnsuresCalledMethods(value = "bag", methods = "shutdown")
    void close() {
      bag.shutdown();
    }
  }
}
