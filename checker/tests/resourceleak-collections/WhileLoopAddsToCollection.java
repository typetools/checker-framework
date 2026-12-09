// A `while` loop whose body inserts into the collection does not dispose of the inserted
// elements.  For example, the iterator of a `CopyOnWriteArrayList` iterates over a snapshot, so the
// loop below exits normally, and the resources that it inserts are never closed.

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.Iterator;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import org.checkerframework.checker.collectionownership.qual.*;
import org.checkerframework.checker.mustcall.qual.*;

class WhileLoopAddsToCollection {

  @CreatesMustCallFor("#1")
  static void refill(List<Resource> list) {}

  void addInIteratorLoop() {
    List<Resource> list = new CopyOnWriteArrayList<>();
    // :: error: unfulfilled.collection.obligations
    list.add(new Resource());
    Iterator<Resource> it = list.iterator();
    while (it.hasNext()) {
      Resource r = it.next();
      r.close();
      r.flush();
      // :: error: unfulfilled.collection.obligations
      list.add(new Resource());
    }
  }

  void addThroughParenthesizedReceiverInIteratorLoop() {
    List<Resource> list = new CopyOnWriteArrayList<>();
    // :: error: unfulfilled.collection.obligations
    list.add(new Resource());
    Iterator<Resource> it = list.iterator();
    while (it.hasNext()) {
      Resource r = it.next();
      r.close();
      r.flush();
      // :: error: unfulfilled.collection.obligations
      (list).add(new Resource());
    }
  }

  // A @CreatesMustCallFor method whose target is the collection can insert into it, too.
  void refillInIteratorLoop() {
    List<Resource> list = new CopyOnWriteArrayList<>();
    // :: error: unfulfilled.collection.obligations
    list.add(new Resource());
    Iterator<Resource> it = list.iterator();
    while (it.hasNext()) {
      Resource r = it.next();
      r.close();
      r.flush();
      // :: error: unfulfilled.collection.obligations
      refill(list);
    }
  }

  @CreatesMustCallFor("#1")
  static int refillAndCount(List<Resource> list) {
    return 0;
  }

  // The CFG converts the result of the call, but the call can still insert into the collection.
  void refillWithWideningInIteratorLoop() {
    List<Resource> list = new CopyOnWriteArrayList<>();
    // :: error: unfulfilled.collection.obligations
    list.add(new Resource());
    Iterator<Resource> it = list.iterator();
    while (it.hasNext()) {
      Resource r = it.next();
      r.close();
      r.flush();
      // :: error: unfulfilled.collection.obligations
      long ignored = refillAndCount(list);
    }
  }

  // The CFG boxes the result of the call, but the call can still insert into the collection.
  void refillWithBoxingInIteratorLoop() {
    List<Resource> list = new CopyOnWriteArrayList<>();
    // :: error: unfulfilled.collection.obligations
    list.add(new Resource());
    Iterator<Resource> it = list.iterator();
    while (it.hasNext()) {
      Resource r = it.next();
      r.close();
      r.flush();
      // :: error: unfulfilled.collection.obligations
      Integer ignored = refillAndCount(list);
    }
  }

  // A lambda in the loop body might insert into the collection when the loop body runs it.
  void addInLambdaInIteratorLoop() {
    List<Resource> list = new CopyOnWriteArrayList<>();
    // :: error: unfulfilled.collection.obligations
    list.add(new Resource());
    Iterator<Resource> it = list.iterator();
    while (it.hasNext()) {
      Resource r = it.next();
      r.close();
      r.flush();
      // The lambda's own CFG does not dispose of the resource that it inserts.
      // :: error: unfulfilled.collection.obligations
      Runnable add = () -> list.add(new Resource());
      add.run();
    }
  }

  // Likewise for a method of an anonymous class in the loop body.
  void addInAnonymousClassInIteratorLoop() {
    List<Resource> list = new CopyOnWriteArrayList<>();
    // :: error: unfulfilled.collection.obligations
    list.add(new Resource());
    Iterator<Resource> it = list.iterator();
    while (it.hasNext()) {
      Resource r = it.next();
      r.close();
      r.flush();
      Runnable add =
          new Runnable() {
            @Override
            public void run() {
              // :: error: unfulfilled.collection.obligations
              list.add(new Resource());
            }
          };
      add.run();
    }
  }

  // A lambda that only disposes of its own argument does not prevent the loop from disposing of
  // the elements.
  void closeInLambdaInIteratorLoop(@OwningCollection List<Resource> list) {
    Iterator<Resource> it = list.iterator();
    while (it.hasNext()) {
      Resource r = it.next();
      java.util.function.Consumer<Resource> dispose =
          x -> {
            x.close();
            x.flush();
          };
      r.close();
      r.flush();
    }
  }

  List<String> resources = new ArrayList<>();

  // A write to a field that a parameter shadows is not a write to the iterated collection.
  void setShadowedFieldInIteratorLoop(@OwningCollection List<Resource> resources) {
    Iterator<Resource> it = resources.iterator();
    while (it.hasNext()) {
      Resource r = it.next();
      this.resources.set(0, "x");
      r.close();
      r.flush();
    }
  }

  // An assignment to a field that a parameter shadows is not an assignment to the iterated
  // collection.
  void assignShadowedFieldInIteratorLoop(@OwningCollection List<Resource> resources) {
    Iterator<Resource> it = resources.iterator();
    while (it.hasNext()) {
      Resource r = it.next();
      this.resources = new ArrayList<>();
      r.close();
      r.flush();
    }
  }

  @InheritableMustCall("close")
  static class Refill {
    @OwningCollection List<Resource> resources = new ArrayList<>();

    @CreatesMustCallFor("this")
    void addOne() {
      resources.add(new Resource());
    }

    // The loop body inserts into the field through a helper, so the loop does not dispose of the
    // inserted elements.
    @CreatesMustCallFor("this")
    void disposeAndRefill() {
      Iterator<Resource> it = resources.iterator();
      while (it.hasNext()) {
        Resource r = it.next();
        r.close();
        r.flush();
        addOne();
      }
      // :: error: unfulfilled.collection.obligations
      resources = new ArrayList<>();
    }

    // As above, but the iterator has the same name as the field.  The loop is still an iterator
    // loop.
    @CreatesMustCallFor("this")
    void disposeAndRefillIteratorNamedLikeField() {
      Iterator<Resource> resources = this.resources.iterator();
      while (resources.hasNext()) {
        Resource r = resources.next();
        r.close();
        r.flush();
        addOne();
      }
      // :: error: unfulfilled.collection.obligations
      this.resources = new ArrayList<>();
    }

    @CreatesMustCallFor("this")
    int addOneAndCount() {
      resources.add(new Resource());
      return 1;
    }

    // As above, but the CFG boxes the result of the helper call.
    @CreatesMustCallFor("this")
    void disposeAndRefillWithBoxing() {
      Iterator<Resource> it = resources.iterator();
      while (it.hasNext()) {
        Resource r = it.next();
        r.close();
        r.flush();
        Integer ignored = addOneAndCount();
      }
      // :: error: unfulfilled.collection.obligations
      resources = new ArrayList<>();
    }

    @CollectionFieldDestructor("resources")
    void close() {
      Iterator<Resource> it = resources.iterator();
      while (it.hasNext()) {
        Resource r = it.next();
        r.close();
        r.flush();
      }
    }
  }

  @InheritableMustCall("close")
  static class DrainRefill {
    @OwningCollection Deque<Resource> resources = new ArrayDeque<>();

    @CreatesMustCallFor("this")
    void addOne() {
      resources.add(new Resource());
    }

    // A loop that empties the field also disposes of the elements that the helper inserts.
    @CreatesMustCallFor("this")
    void drainAndRefill() {
      while (!resources.isEmpty()) {
        Resource r = resources.poll();
        r.close();
        r.flush();
        addOne();
      }
      resources = new ArrayDeque<>();
    }

    @CollectionFieldDestructor("resources")
    void close() {
      while (!resources.isEmpty()) {
        Resource r = resources.poll();
        r.close();
        r.flush();
      }
    }
  }
}
