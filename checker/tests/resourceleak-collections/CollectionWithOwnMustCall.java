// A resource collection that itself has a must-call method, in addition to the must-call methods
// of its elements.  Tests:
//  - passing such a collection to a parameter that is both @Owning and @OwningCollection
//    transfers both the collection's own obligation and the obligations of its elements;
//  - assigning such a collection to an @OwningCollection field that is not @Owning does not
//    transfer the collection's own obligation;
//  - a method that is not a constructor cannot reassign an @OwningCollection field whose
//    elements' obligations are unfulfilled, even if the method is @CreatesMustCallFor("this").

import java.util.ArrayList;
import org.checkerframework.checker.collectionownership.qual.*;
import org.checkerframework.checker.mustcall.qual.*;

@InheritableMustCall("shutdown")
class ShutdownList extends ArrayList<Resource> {
  void shutdown() {}
}

class CollectionWithOwnMustCall {

  static @OwningCollection ShutdownList make() {
    ShutdownList list = new ShutdownList();
    list.add(new Resource());
    return list;
  }

  static void takeBoth(@Owning @OwningCollection ShutdownList list) {
    for (Resource r : list) {
      r.close();
      r.flush();
    }
    list.shutdown();
  }

  static void takeElementsOnly(@OwningCollection ShutdownList list) {
    for (Resource r : list) {
      r.close();
      r.flush();
    }
  }

  void passToBoth() {
    ShutdownList list = make();
    takeBoth(list);
  }

  void passToElementsOnly() {
    // :: error: required.method.not.called
    ShutdownList list = make();
    takeElementsOnly(list);
  }
}

@InheritableMustCall("close")
class NonOwningFieldHolder {
  // Not @Owning, so the field does not take ownership of the collection itself, and the
  // collection's own obligation (shutdown) is never fulfilled.
  // :: error: required.method.not.called
  @OwningCollection ShutdownList items = new ShutdownList();

  @CreatesMustCallFor("this")
  void replace() {
    // :: error: required.method.not.called
    ShutdownList list = new ShutdownList();
    list.add(new Resource());
    // `items` is @OwningCollection at the start of a method that is not a constructor, so the
    // assignment would discard the obligations of its elements.
    // :: error: unfulfilled.collection.obligations
    items = list;
  }

  @CollectionFieldDestructor("items")
  public void close() {
    for (Resource r : items) {
      r.close();
      r.flush();
    }
  }
}
