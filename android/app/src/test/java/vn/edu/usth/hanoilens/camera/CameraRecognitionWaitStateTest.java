package vn.edu.usth.hanoilens.camera;

import static org.junit.Assert.assertEquals;

import org.junit.Test;
import vn.edu.usth.hanoilens.viewmodel.CameraCaptureViewModel;
import vn.edu.usth.hanoilens.viewmodel.CameraCaptureViewModel.RecognitionWaitState;

public class CameraRecognitionWaitStateTest {

    @Test
    public void nextStateOnPhotoReadyAdvancesSavingToAnalyzing() {
        assertEquals(
                RecognitionWaitState.ANALYZING_AI,
                CameraCaptureViewModel.nextStateOnPhotoReady(RecognitionWaitState.SAVING_PHOTO));
        assertEquals(
                RecognitionWaitState.ANALYZING_AI,
                CameraCaptureViewModel.nextStateOnPhotoReady(null));
    }

    @Test
    public void nextStateOnPhotoReadyPreservesSlowNetworkState() {
        assertEquals(
                RecognitionWaitState.SLOW_NETWORK,
                CameraCaptureViewModel.nextStateOnPhotoReady(RecognitionWaitState.SLOW_NETWORK));
    }

    @Test
    public void nextStateOnSlowTimerUpgradesActiveWaitStatesOnly() {
        assertEquals(
                RecognitionWaitState.SLOW_NETWORK,
                CameraCaptureViewModel.nextStateOnSlowTimer(RecognitionWaitState.SAVING_PHOTO));
        assertEquals(
                RecognitionWaitState.SLOW_NETWORK,
                CameraCaptureViewModel.nextStateOnSlowTimer(RecognitionWaitState.ANALYZING_AI));
        assertEquals(
                RecognitionWaitState.HIDDEN,
                CameraCaptureViewModel.nextStateOnSlowTimer(RecognitionWaitState.HIDDEN));
        assertEquals(
                RecognitionWaitState.HIDDEN,
                CameraCaptureViewModel.nextStateOnSlowTimer(null));
    }
}
