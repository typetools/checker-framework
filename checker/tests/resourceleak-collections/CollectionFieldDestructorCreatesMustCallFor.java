// A call to a method that is both `@CreatesMustCallFor("this")` and
// `@CollectionFieldDestructor("drained")` can insert into every owning collection field except
// `drained`, whose elements the method disposes of on normal return.

import java.io.Closeable;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import org.checkerframework.checker.collectionownership.qual.*;
import org.checkerframework.checker.mustcall.qual.*;

class CollectionFieldDestructorCreatesMustCallFor implements Closeable {

  List<Resource> drained = new ArrayList<>();

  List<Resource> filled = new ArrayList<>();

  @CreatesMustCallFor("this")
  @CollectionFieldDestructor("drained")
  void drainAndFill(@Owning Resource r) {
    for (Resource d : drained) {
      d.close();
      d.flush();
    }
    filled.add(r);
  }

  @CreatesMustCallFor("this")
  @CollectionFieldDestructor("drained")
  void drainOrThrow(boolean fail) throws IOException {
    for (Resource d : drained) {
      d.close();
      d.flush();
    }
    if (fail) {
      throw new IOException();
    }
  }

  @CreatesMustCallFor("this")
  void resetDrained(@Owning Resource r) {
    drainAndFill(r);
    drained = new ArrayList<>();
  }

  @CreatesMustCallFor("this")
  void resetFilled(@Owning Resource r) {
    drainAndFill(r);
    // :: error: unfulfilled.collection.obligations
    filled = new ArrayList<>();
  }

  // The postcondition does not hold if `drainOrThrow` throws an exception.
  @CreatesMustCallFor("this")
  void resetDrainedAfterFailure(boolean fail) {
    try {
      drainOrThrow(fail);
    } catch (IOException e) {
      // :: error: unfulfilled.collection.obligations
      drained = new ArrayList<>();
    }
  }

  @Override
  @CollectionFieldDestructor({"drained", "filled"})
  public void close() {
    for (Resource r : drained) {
      r.close();
      r.flush();
    }
    for (Resource r : filled) {
      r.close();
      r.flush();
    }
  }
}
