// An enhanced `for` loop whose body inserts into the collection does not dispose of the inserted
// elements.  For example, the iterator of a `CopyOnWriteArrayList` iterates over a snapshot, so the
// loop below exits normally, and the resources that it inserts are never closed.

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import org.checkerframework.checker.collectionownership.qual.*;
import org.checkerframework.checker.mustcall.qual.*;

class EnhancedForLoopAddsToCollection {

  void addInLoop() {
    List<Resource> list = new CopyOnWriteArrayList<>();
    // :: error: unfulfilled.collection.obligations
    list.add(new Resource());
    for (Resource r : list) {
      r.close();
      r.flush();
      // :: error: unfulfilled.collection.obligations
      list.add(new Resource());
    }
  }

  void addInLoopThroughParenthesizedReceiver() {
    List<Resource> list = new CopyOnWriteArrayList<>();
    // :: error: unfulfilled.collection.obligations
    list.add(new Resource());
    for (Resource r : list) {
      r.close();
      r.flush();
      // :: error: unfulfilled.collection.obligations
      (list).add(new Resource());
    }
  }

  void addInLoopOverParenthesizedCollection() {
    List<Resource> list = new CopyOnWriteArrayList<>();
    // :: error: unfulfilled.collection.obligations
    list.add(new Resource());
    for (Resource r : (list)) {
      r.close();
      r.flush();
      // :: error: unfulfilled.collection.obligations
      ((list)).add(new Resource());
    }
  }

  void addInLoopThroughCastReceiver() {
    List<Resource> list = new CopyOnWriteArrayList<>();
    // :: error: unfulfilled.collection.obligations
    list.add(new Resource());
    for (Resource r : list) {
      r.close();
      r.flush();
      // :: error: unfulfilled.collection.obligations
      ((@OwningCollection List<Resource>) list).add(new Resource());
    }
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
      for (Resource r : resources) {
        r.close();
        r.flush();
        addOne();
      }
      // :: error: unfulfilled.collection.obligations
      resources = new ArrayList<>();
    }

    // The same as disposeAndRefill, but `addOne()` is called in a lambda.  The call itself is also
    // an
    // error, because a lambda can run after the method that contains it returns.
    @CreatesMustCallFor("this")
    void disposeAndRefillInLambda() {
      for (Resource r : resources) {
        r.close();
        r.flush();
        // :: error: reset.not.owning
        Runnable refill = () -> addOne();
        refill.run();
      }
      // :: error: unfulfilled.collection.obligations
      resources = new ArrayList<>();
    }

    // The same as disposeAndRefill, but `addOne()` is called in an anonymous class.  The call
    // itself is also an error, because `run()` is not annotated with `@CreatesMustCallFor`.
    @CreatesMustCallFor("this")
    void disposeAndRefillInAnonymousClass() {
      for (Resource r : resources) {
        r.close();
        r.flush();
        new Runnable() {
          @Override
          public void run() {
            // :: error: reset.not.owning
            addOne();
          }
        }.run();
      }
      // :: error: unfulfilled.collection.obligations
      resources = new ArrayList<>();
    }

    @CreatesMustCallFor("this")
    int addOneAndCount() {
      resources.add(new Resource());
      return 1;
    }

    @CreatesMustCallFor("this")
    Integer addOneAndCountBoxed() {
      resources.add(new Resource());
      return 1;
    }

    // The same as disposeAndRefill, but the CFG boxes the result of the helper call.
    @CreatesMustCallFor("this")
    void disposeAndRefillWithBoxing() {
      for (Resource r : resources) {
        r.close();
        r.flush();
        Integer ignored = addOneAndCount();
      }
      // :: error: unfulfilled.collection.obligations
      resources = new ArrayList<>();
    }

    // The same as disposeAndRefill, but the CFG unboxes the result of the helper call.
    @CreatesMustCallFor("this")
    void disposeAndRefillWithUnboxing() {
      for (Resource r : resources) {
        r.close();
        r.flush();
        int ignored = addOneAndCountBoxed();
      }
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

  // Inserting a null literal creates no obligation, so it does not disqualify the disposal loop.
  void addNullInLoop() {
    List<Resource> list = new CopyOnWriteArrayList<>();
    list.add(new Resource());
    for (Resource r : list) {
      r.close();
      r.flush();
      list.add((Resource) null);
    }
  }
}
