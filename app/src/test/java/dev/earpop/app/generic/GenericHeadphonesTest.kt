package dev.earpop.app.generic

import org.junit.Assert.assertEquals
import org.junit.Test

class GenericHeadphonesTest {
    @Test
    fun `classifies common name patterns`() {
        assertEquals(HeadphoneType.OVER_EAR, classifyHeadphoneType("Sony WH-1000XM5"))
        assertEquals(HeadphoneType.OVER_EAR, classifyHeadphoneType("AirPods Max"))
        assertEquals(HeadphoneType.OVER_EAR, classifyHeadphoneType("Bose QuietComfort 45"))
        assertEquals(HeadphoneType.OVER_EAR, classifyHeadphoneType("头戴式蓝牙耳机"))
        assertEquals(HeadphoneType.CLIP, classifyHeadphoneType("Huawei FreeClip"))
        assertEquals(HeadphoneType.CLIP, classifyHeadphoneType("耳夹式耳机"))
        assertEquals(HeadphoneType.CLIP, classifyHeadphoneType("Baseus Bass 15 Clip"))
        assertEquals(HeadphoneType.IN_EAR, classifyHeadphoneType("Redmi Buds 5"))
        assertEquals(HeadphoneType.IN_EAR, classifyHeadphoneType("QCY T13"))
        assertEquals(HeadphoneType.IN_EAR, classifyHeadphoneType("Unknown Device"))
    }

    @Test
    fun `unknown names default to in-ear`() {
        assertEquals(HeadphoneType.IN_EAR, classifyHeadphoneType(""))
        assertEquals(HeadphoneType.IN_EAR, classifyHeadphoneType("BT-042"))
    }
}
