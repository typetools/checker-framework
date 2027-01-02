/*
 * @test
 * @summary Test that the Checker Framework recognizes annotations whose packages the build
 * relocates when it creates checker.jar.  The build relocates packages such as com.google and
 * org.codehaus, and relocation also rewrites every string literal and class literal that names a
 * class in those packages.  Unlike the JUnit tests, the jtreg tests run the relocated checker.jar,
 * so they detect a name that relocation rewrites.
 *
 * @compile/fail/ref=ErrorProneFormatMethod.goal -XDrawDiagnostics -Anomsgtext -processor org.checkerframework.checker.formatter.FormatterChecker ErrorProneFormatMethod.java
 * @compile/fail/ref=JaninoNullness.goal -XDrawDiagnostics -Anomsgtext -processor org.checkerframework.checker.nullness.NullnessChecker JaninoNullness.java
 */

public class Main {}
