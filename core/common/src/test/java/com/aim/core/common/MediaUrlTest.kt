package com.aim.core.common

import org.junit.Assert.assertEquals
import org.junit.Test

class MediaUrlTest {
    @Test fun joinsRelativeObjectPathToApiBase() {
        assertEquals(
            "http://192.168.0.105:10002/object/u1/a.jpg",
            MediaUrl.resolve("/object/u1/a.jpg", "http://192.168.0.105:10002/"),
        )
    }

    @Test fun joinsSchemeLessPathToApiBase() {
        assertEquals(
            "https://api-im.alsoapp.com/object/a.jpg",
            MediaUrl.resolve("object/a.jpg", "https://api-im.alsoapp.com"),
        )
    }

    @Test fun rewritesLoopbackHostToApiBase() {
        assertEquals(
            "http://192.168.0.105:10002/object/a.jpg?x=1",
            MediaUrl.resolve("http://127.0.0.1:10005/object/a.jpg?x=1", "http://192.168.0.105:10002"),
        )
        assertEquals(
            "https://api-im.alsoapp.com/object/a.jpg",
            MediaUrl.resolve("http://localhost:10005/object/a.jpg", "https://api-im.alsoapp.com"),
        )
    }

    @Test fun preservesPublicLocalAndContentUrls() {
        assertEquals("https://cdn.example.com/a.jpg", MediaUrl.resolve("https://cdn.example.com/a.jpg", "http://192.168.0.105:10002"))
        assertEquals("content://media/external/images/1", MediaUrl.resolve("content://media/external/images/1", "http://192.168.0.105:10002"))
        assertEquals("file:///tmp/a.jpg", MediaUrl.resolve("file:///tmp/a.jpg", "http://192.168.0.105:10002"))
        assertEquals("", MediaUrl.resolve("  ", "http://192.168.0.105:10002"))
    }
}