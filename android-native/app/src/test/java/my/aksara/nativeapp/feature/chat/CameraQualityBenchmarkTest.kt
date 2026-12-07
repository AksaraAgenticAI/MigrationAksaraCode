package my.aksara.nativeapp.feature.chat
import org.junit.Assert.*
import org.junit.Test
class CameraQualityBenchmarkTest {
    @Test fun comparisonIsDescriptiveNotRanked() {
        val a=CameraBenchmarkSample(4000,3000,CameraImageMetrics(40,30,2,12),90)
        val b=CameraBenchmarkSample(2000,1500,CameraImageMetrics(50,25,1,8),120)
        val report=CameraQualityBenchmark.report(a,b)
        assertTrue(report.contains("4000×3000 / 2000×1500"))
        assertTrue(report.contains("Clipped pixels: 2% / 1%"))
        assertTrue(report.contains("No quality ranking"))
    }
}
