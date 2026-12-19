// A `@CreatesMustCallFor` method whose target is a resource collection can insert into it, so a
// call gives the collection obligations again.

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import org.checkerframework.checker.collectionownership.qual.*;
import org.checkerframework.checker.mustcall.qual.*;

class CreatesMustCallForCollectionTarget {

  static class Bag extends ArrayList<Resource> {
    @CreatesMustCallFor("this")
    void refill() {}
  }

  @CreatesMustCallFor("#1")
  static void refill(List<Resource> list) {}

  @CreatesMustCallFor("#1")
  static void refillOrThrow(List<Resource> list) throws IOException {}

  // If `refillOrThrow` throws an exception, the caller of `forwardRefillOrThrow` still owns `list`.
  static void forwardRefillOrThrow(@OwningCollection List<Resource> list) throws IOException {
    refillOrThrow(list);
    for (Resource r : list) {
      r.close();
      r.flush();
    }
  }

  void receiverRefilledAfterDisposal() {
    Bag bag = new Bag();
    bag.add(new Resource());
    for (Resource r : bag) {
      r.close();
      r.flush();
    }
    // :: error: unfulfilled.collection.obligations
    bag.refill();
  }

  void receiverRefilledAndDisposedAgain() {
    Bag bag = new Bag();
    bag.add(new Resource());
    for (Resource r : bag) {
      r.close();
      r.flush();
    }
    bag.refill();
    for (Resource r : bag) {
      r.close();
      r.flush();
    }
  }

  // After the call, the collection may hold resources, so it cannot be cleared.
  void clearAfterRefill() {
    List<Resource> list = new ArrayList<>();
    refill(list);
    // :: error: method.invocation
    list.clear();
    for (Resource r : list) {
      r.close();
      r.flush();
    }
  }

  void closeThenRefillThenFlush() {
    List<Resource> list = new ArrayList<>();
    list.add(new Resource());
    for (Resource r : list) {
      r.close();
    }
    // :: error: unfulfilled.collection.obligations
    refill(list);
    for (Resource r : list) {
      r.flush();
    }
  }

  void flushThenRefillThenClose() {
    List<Resource> list = new ArrayList<>();
    list.add(new Resource());
    for (Resource r : list) {
      r.flush();
    }
    // :: error: unfulfilled.collection.obligations
    refill(list);
    for (Resource r : list) {
      r.close();
    }
  }

  // A refill can insert elements that the loop's snapshot iterator never visits.
  void refillInDisposalLoop() {
    List<Resource> list = new CopyOnWriteArrayList<>();
    // :: error: unfulfilled.collection.obligations
    list.add(new Resource());
    for (Resource r : list) {
      r.close();
      r.flush();
      // :: error: unfulfilled.collection.obligations
      refill(list);
    }
  }

  // The call might insert and then throw an exception
  void clearAfterFailedRefill() {
    List<Resource> list = new ArrayList<>();
    try {
      refillOrThrow(list);
    } catch (IOException e) {
      // :: error: method.invocation
      list.clear();
    }
    for (Resource r : list) {
      r.close();
      r.flush();
    }
  }

  // A borrowed collection cannot gain obligations.
  void refillBorrowed(List<Resource> list) {
    // :: error: reset.not.owning
    refill(list);
  }
}
