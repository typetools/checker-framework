// A `forEach` call whose action inserts into the collection does not dispose of the inserted
// elements.  For example, `CopyOnWriteArrayList.forEach` iterates over a snapshot, so the
// resources that the action inserts are never closed.

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import org.checkerframework.checker.collectionownership.qual.*;
import org.checkerframework.checker.mustcall.qual.*;

class ForEachAddsToCollection {
  void add() {
    List<Resource> list = new CopyOnWriteArrayList<>();
    // :: error: unfulfilled.collection.obligations
    list.add(new Resource());
    list.forEach(r -> {
      r.close();
      r.flush();
      // :: error: unfulfilled.collection.obligations
      list.add(new Resource());
    });
  }

  @CreatesMustCallFor("#1")
  void refill(List<Resource> list) {}

  // :: error: unfulfilled.collection.obligations
  void refillInLambda(@OwningCollection List<Resource> list) {
    list.forEach(r -> {
      r.close();
      r.flush();
      // :: error: unfulfilled.collection.obligations
      refill(list);
    });
  }

  // :: error: unfulfilled.collection.obligations
  void assignParameter(@OwningCollection List<Resource> list, Resource other) {
    list.forEach(r -> {
      r = other;
      r.close();
      r.flush();
    });
  }

  void otherCollection(@OwningCollection List<Resource> list, List<String> results) {
    list.forEach(r -> {
      r.close();
      r.flush();
      results.add("disposed");
    });
    checkArgIsOCWO(list);
  }

  @InheritableMustCall("close")
  static class Refill {
    @OwningCollection List<Resource> resources = new ArrayList<>();

    @CreatesMustCallFor("this")
    void addOne() {
      resources.add(new Resource());
    }

    @CreatesMustCallFor("this")
    void disposeAndRefill() {
      resources.forEach(r -> {
        r.close();
        r.flush();
        addOne();
      });
      // :: error: unfulfilled.collection.obligations
      resources = new ArrayList<>();
    }

    @CreatesMustCallFor("this")
    void assignField() {
      resources.forEach(r -> {
        r.close();
        r.flush();
        // :: error: unfulfilled.collection.obligations
        resources = new ArrayList<>();
      });
      // :: error: unfulfilled.collection.obligations
      resources = new ArrayList<>();
    }

    @CollectionFieldDestructor("resources")
    void close() {
      for (Resource r : resources) {
        r.close();
        r.flush();
      }
    }
  }

  void checkArgIsOCWO(@OwningCollectionWithoutObligation Iterable<Resource> resources) {}
}
