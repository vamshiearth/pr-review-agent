package com.vamshi.pragent.repo;
/** Deprecated holder: repository interfaces used to be nested here, but
 *  Spring Data's classpath scanning does not detect nested interfaces in
 *  every environment (the test context found 0). Each repository is now a
 *  top-level interface in this package (e.g. AppUserRepository). */
public final class Repos { private Repos(){} }
