// An indexed `for` loop whose body might insert into the collection does not dispose of the
// inserted elements.  For example, an insertion at index 0 shifts the other elements up, so the
// loop never visits the inserted element.

import java.util.ArrayList;
import java.util.List;
import org.checkerframework.checker.collectionownership.qual.*;
import org.checkerframework.checker.mustcall.qual.*;

class IndexedLoopAddsToCollection {

  @CreatesMustCallFor("#1")
  static void refill(List<Resource> list) {}

  void refillInLoop() {
    List<Resource> list = new ArrayList<>();
    // :: error: unfulfilled.collection.obligations
    list.add(new Resource());
    for (int i = 0; i < list.size(); i++) {
      list.get(i).close();
      list.get(i).flush();
      // :: error: unfulfilled.collection.obligations
      refill(list);
    }
  }

  @InheritableMustCall("close")
  static class Refill {
    @OwningCollection List<Resource> resources = new ArrayList<>();

    @CreatesMustCallFor("this")
    void addOne() {
      resources.add(0, new Resource());
    }

    @CreatesMustCallFor("this")
    void disposeAndRefill() {
      for (int i = 0; i < resources.size(); i++) {
        resources.get(i).close();
        resources.get(i).flush();
        addOne();
      }
      // :: error: unfulfilled.collection.obligations
      resources = new ArrayList<>();
    }

    @CollectionFieldDestructor("resources")
    void close() {
      for (int i = 0; i < resources.size(); i++) {
        resources.get(i).close();
        resources.get(i).flush();
      }
    }
  }
}
