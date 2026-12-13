package com.vamshi.pragent.config;
/** Retired: this class used to register the repository beans manually
 *  (JpaRepositoryFactory) because the repositories were nested interfaces
 *  inside Repos, which Spring Data's classpath scanning does not detect.
 *  The repositories are now top-level interfaces in com.vamshi.pragent.repo
 *  and are registered by Spring Data scanning, so no manual beans remain. */
public final class RepoBeans { private RepoBeans(){} }
