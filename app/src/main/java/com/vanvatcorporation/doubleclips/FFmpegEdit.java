// TODO: CapCut transition in the way that in a 2s transition, it take 0.6s of the end of clipA and 1.4s of the start of clipB, if the clip is cut from the end
//  in our case it's endClipTrim, then it extend to the 0.6s to match the lost clip from transition merging. If it does not have enough endClipTrim,
//  e.g. 0.3s trim only from clipA then it just freeze the frame fro another 0.3s, if it does not have any endClipTrim at all, then the entire 0.6s
//  will be the last frame of clipA, entirely
//  Audio will be merged too
//  .
//  We uses ffmpeg so it should be 1s equally for both clip. So in order to do it, we will need to get the transition duration before the FXCommandEmmiter.java.
//  which then add the "tpad=stop_mode=clone:stop_duration=n" with n is the half of transition duration to the clipA before transition. No need to set "apad=pad_dur=2"
//  for audio-filter-complex because it will not output anything once the sound run out
//  .
//  .
//  .
//  AI Link: https://copilot.microsoft.com/shares/nw39hkpxpiAxGq55Hy5xa



// TODO: Rewritten by AI:






// TODO: Implement a CapCut-style transition where, in a 2s transition, 0.6s comes from the end of clipA and
//  1.4s from the start of clipB. If the cut is at the end (endClipTrim), extend it by 0.6s to make up for
//  what’s lost during the merge. If endClipTrim is less than 0.6s (e.g., 0.3s), freeze the last frame for
//  the remaining 0.3s. If there’s no endClipTrim, use the last frame of clipA for the full 0.6s.
//  Audio should be merged as well.
//  .
//  Using ffmpeg, the transition should be 1s from each clip. To achieve this, get the transition
//  duration before FXCommandEmitter.java, then add "tpad=stop_mode=clone:stop_duration=n" to clipA
//  before the transition, where n is half the transition duration. No need to use "apad=pad_dur=2"
//  for audio-filter-complex since it won’t output anything once the sound ends.


package com.vanvatcorporation.doubleclips;


import com.vanvatcorporation.doubleclips.i18n.I18n;
import static com.vanvatcorporation.doubleclips.FFmpegEditNative.hardwareAcceleratedName;

import android.content.Context;

import com.arthenica.ffmpegkit.FFmpegKit;
import com.arthenica.ffmpegkit.ReturnCode;
import com.arthenica.ffmpegkit.Statistics;
import com.vanvatcorporation.doubleclips.activities.EditingActivity;
import com.vanvatcorporation.doubleclips.activities.main.MainAreaScreen;
import com.vanvatcorporation.doubleclips.constants.Constants;
import com.vanvatcorporation.doubleclips.helper.IOHelper;
import com.vanvatcorporation.doubleclips.impl.java.ArrayListImpl;
import com.vanvatcorporation.doubleclips.impl.java.RunnableImpl;
import com.vanvatcorporation.doubleclips.manager.LoggingManager;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Queue;
import java.util.concurrent.Executors;

public class FFmpegEdit {
    public static FfmpegRenderQueue queue = new FfmpegRenderQueue();
    public static void runAnyCommand(Context context, String cmd, String taskName) {
        runAnyCommand(context, cmd, taskName, "Ran command!", "Command failed: ", true);
    }

    public static void runAnyCommand(Context context, String cmd, String taskName,
                                     Runnable onSuccessRunnable, Runnable onFailRunnable,
                                     RunnableImpl onLogRunnable, RunnableImpl onStatisticsRunnable) {
        FFmpegEditNative.runAnyCommand(context, cmd, taskName, "Ran command!", "Command failed: ", true, onSuccessRunnable, onFailRunnable, onLogRunnable, onStatisticsRunnable);
    }

    public static void runAnyCommand(Context context, String cmd, String taskName, String successMessage, String failMessage, boolean includeFullReport) {
        FFmpegEditNative.runAnyCommand(context, cmd, taskName, successMessage, failMessage, includeFullReport, () -> {
        }, () -> {
        }, new RunnableImpl() {
            @Override
            public <T> void runWithParam(T param) {

            }
        }, new RunnableImpl() {
            @Override
            public <T> void runWithParam(T param) {

            }
        });
    }





    public static void generateSolidColorImage(Context context, String projectClipPath, String colorHex)
    {
        String emptyImagePath = IOHelper.getNextIndexPathInFolder(context, IOHelper.CombinePath(projectClipPath), "solid_color_", ".png", false);
        runAnyCommand(context,
                "-f lavfi -i color=c=#" + colorHex + ":s=100x100 -frames:v 1 \"" + emptyImagePath + "\"",
                "Solid Image Generation");
    }


    public static String generateExportCmdPartially(Context context, RenderSettings renderSettings,
                                                    int clipCount, int clipOffset) {
        EditingActivity.Clip[] clips = new EditingActivity.Clip[clipCount];
        int currentClipCount = 0;
        for (EditingActivity.Track track : renderSettings.timeline.tracks) {
            if(currentClipCount >= clipCount) break;
            for (EditingActivity.Clip clip : track.clips) {
                if(currentClipCount >= clipCount) break;

                if(clipOffset > 0) {
                    clipOffset--;
                    continue;
                }

                clips[currentClipCount] = clip;
                currentClipCount++;
            }
        }

        renderSettings.setClips(clips);

        return generateExportCmdPartially(context, renderSettings);
    }

    public static String generateExportCmdPartially(Context context, RenderSettings templateSettings) {

        FfmpegFilterComplexTags tags = new FfmpegFilterComplexTags();

        StringBuilder cmd = new StringBuilder();

        // Use the beginning as base
        if(templateSettings.renderingIndex > 0)
        {
            String previousRenderedClipPath = IOHelper.CombinePath(templateSettings.data.getProjectPath(), ((templateSettings.renderingIndex - 1) + "_") + Constants.DEFAULT_EXPORT_CLIP_FILENAME);

            cmd.append(templateSettings.settings.isUseHardwareAccel() ? "-hwaccel " + hardwareAcceleratedName + " " : "").append("-i \"").append(previousRenderedClipPath).append("\" ");

        }
        else {
            cmd.append("-f lavfi -i color=c=black:s=")
                    .append(templateSettings.settings.getRenderVideoWidth(templateSettings.isTemplateCommand)).append("x").append(templateSettings.settings.getRenderVideoHeight(templateSettings.isTemplateCommand))
                    .append(":r=").append(templateSettings.settings.getFrameRate()).append(" -t ").append(templateSettings.timeline.duration).append(" ");
        }




        StringBuilder filterComplex = new StringBuilder();
        StringBuilder audioInputs = new StringBuilder();
        StringBuilder audioMaps = new StringBuilder();

        int inputLayerIndex = 0;
        int inputMediaIndex = 0;
        int audioClipCount = 0;


        int keyframeClipIndex = 0;
        final java.util.Map<EditingActivity.Clip, String> cleanedVideoSound = new java.util.IdentityHashMap<>();   // voice clean-up of a video: its sound comes from here
        // --- Inserting file path into -i ---

        for (int i = 0; i < templateSettings.clips.length; i++) {
            EditingActivity.Clip clip = templateSettings.clips[i];

            String inputPath;
            if (templateSettings.isTemplateCommand && clip.isLockedForTemplate()) {
                inputPath = Constants.DEFAULT_TEMPLATE_CLIP_STATIC_MARK(clip.getClipName());
            } else if (templateSettings.isTemplateCommand) {
                inputPath = Constants.DEFAULT_TEMPLATE_CLIP_MARK(i);
            } else if (clip.removeBackground && clip.type == EditingActivity.ClipType.IMAGE && IOHelper.isFileExist(clip.getCutoutPath(templateSettings.data.getProjectPath()))) {
                inputPath = clip.getCutoutPath(templateSettings.data.getProjectPath());
            } else {
                // A voice clean-up exports its cleaned copy (made now when it is missing); same length as the original.
                // A video keeps its file for the picture and gets the cleaned sound as an input of its own, below.
                String cleaned = clip.type == EditingActivity.ClipType.VIDEO ? null : VoiceCleanup.exportPath(templateSettings.data.getProjectPath(), clip);
                inputPath = cleaned != null ? cleaned : clip.getAbsolutePath(templateSettings.data);
            }

            switch (clip.type) {
                case VIDEO:
                case IMAGE:
                    cmd.append("-f lavfi -i \"nullsrc=size=")
                            .append(templateSettings.settings.getRenderVideoWidth(templateSettings.isTemplateCommand)).append("x").append(templateSettings.settings.getRenderVideoHeight(templateSettings.isTemplateCommand))
                            .append(":rate=").append(templateSettings.settings.getFrameRate()).append(",format=yuva420p\"").append(" ");

                    String frameFilter =
                            clip.type == EditingActivity.ClipType.IMAGE ?
                                    "-loop 1 -t " + clip.duration + " -framerate " + templateSettings.settings.getFrameRate() + " " :
                                    "";

                    // For VIDEO clips, add hwaccel if enabled; IMAGE/SCENE frames do not use MediaCodec
                    boolean addHwAccel = clip.type == EditingActivity.ClipType.VIDEO
                            && templateSettings.settings.isUseHardwareAccel()
                            && !templateSettings.isTemplateCommand;
                    cmd.append(templateSettings.isTemplateCommand ? "" : frameFilter)
                            .append(addHwAccel ? "-hwaccel " + hardwareAcceleratedName + " " : "")
                            .append(templateSettings.isTemplateCommand ? "" : keyframesOnlyOption(context, clip, inputPath, (int) templateSettings.settings.getFrameRate()))
                            .append("-i \"").append(inputPath).append("\" ");

                    if (clip.type == EditingActivity.ClipType.VIDEO && clip.removeBackground) {
                        String maskPath = clip.getCutoutPath(templateSettings.data.getProjectPath()) + ".mp4";
                        if (IOHelper.isFileExist(maskPath)) {
                            cmd.append(templateSettings.settings.isUseHardwareAccel() ? "-hwaccel " + hardwareAcceleratedName + " " : "")
                                    .append("-i \"").append(maskPath).append("\" ");
                        }
                    }
                    if (clip.type == EditingActivity.ClipType.VIDEO && !templateSettings.isTemplateCommand && clip.isClipHasAudio() && !clip.isMute() && !isTrackMuted(templateSettings, clip)) {
                        String cleanedSound = VoiceCleanup.exportPath(templateSettings.data.getProjectPath(), clip);
                        if (cleanedSound != null) {
                            cleanedVideoSound.put(clip, cleanedSound);
                            cmd.append("-i \"").append(cleanedSound).append("\" ");
                        }
                    }
                    break;
                case SCENE_3D:
                    cmd.append("-f lavfi -i \"nullsrc=size=")
                            .append(templateSettings.settings.getRenderVideoWidth(templateSettings.isTemplateCommand)).append("x").append(templateSettings.settings.getRenderVideoHeight(templateSettings.isTemplateCommand))
                            .append(":rate=").append(templateSettings.settings.getFrameRate()).append(",format=yuva420p\"").append(" ");

                    String scenePath = IOHelper.CombinePath(templateSettings.data.getProjectPath(), "temp_scenes", clip.getClipName().replace(".", "_")) + "/frame_%05d.png";
                    cmd.append("-framerate ").append(templateSettings.settings.getFrameRate()).append(" -i \"").append(scenePath).append("\" ");
                    break;
                case AUDIO:
                    cmd.append("-i \"").append(inputPath).append("\" ");
                    break;
                case TEXT:
                    cmd.append("-f lavfi -i \"nullsrc=size=")
                            .append(templateSettings.settings.getRenderVideoWidth(templateSettings.isTemplateCommand)).append("x").append(templateSettings.settings.getRenderVideoHeight(templateSettings.isTemplateCommand))
                            .append(":rate=").append(templateSettings.settings.getFrameRate()).append(",format=yuva420p\"").append(" ");
                    break;

            }
        }



        // --- Inputting clips from -i ---
        String baseTag = "[base]";
        filterComplex.append("[").append(inputLayerIndex).append(":v]trim=duration=").append(templateSettings.timeline.duration).append(",setpts=PTS-STARTPTS").append(baseTag).append(";\n");
        tags.storeTag(baseTag);
        inputLayerIndex++;
        inputMediaIndex++;

        for (int clipIndex = 0; clipIndex < templateSettings.clips.length; clipIndex++) {
            EditingActivity.Clip clip = templateSettings.clips[clipIndex];

            String clipLabel = "[video-" + inputMediaIndex + "]";
            String transparentLabel = "[trans-" + inputMediaIndex + "]";
            String outputLabel = "[trans-video-" + inputMediaIndex + "]";


            String audioLabel = "[audio-" + inputMediaIndex + "]";


            // Transition extension: the timeline never moves, so a clip in a transition is made longer on the side of the blend.
            // The second clip shows from the window's start (preRoll, before its own start), the first one until the window's end
            // (postRoll, past its own end). See TransitionTiming for the modes.
            TransitionTiming.Window windowBefore = clipIndex > 0 ? FXCommandEmitter.windowBetween(templateSettings.clips[clipIndex - 1], clip) : null;
            TransitionTiming.Window windowAfter = clipIndex + 1 < templateSettings.clips.length ? FXCommandEmitter.windowBetween(clip, templateSettings.clips[clipIndex + 1]) : null;
            final float preRoll = windowBefore == null ? 0f : windowBefore.preRoll(clip.startTime);
            final float postRoll = windowAfter == null ? 0f : windowAfter.postRoll(clip.startTime + clip.duration);

            // A reversed clip is turned round at the very end of its chain, so until then its head is what shows last.
            final float headRoll = clip.isReverse() ? postRoll : preRoll;
            final float tailRoll = clip.isReverse() ? preRoll : postRoll;

            // Both ends are filled with the footage the trim cut off there, as far as it goes, and then with a held picture
            // (tpad). Footage before the clip is only used at normal speed: a speed curve starts at the clip's first frame.
            final float headMedia = clip.type == EditingActivity.ClipType.VIDEO && !templateSettings.isTemplateCommand && !templateSettings.isTrimAllowed
                    && clip.timeMapSnapshot().isIdentity() ? Math.min(Math.max(clip.startClipTrim, 0f), headRoll) : 0f;
            final float headFreeze = headRoll - headMedia;
            final float tailMedia = clip.type == EditingActivity.ClipType.VIDEO ? Math.min(Math.max(clip.endClipTrim, 0f), tailRoll) : 0f;
            final float tailFreeze = tailRoll - tailMedia;
            // Goes right after the step that puts the clip on the timeline: the footage before the clip belongs before its start.
            final String headShift = headMedia > 0f ? ",setpts=PTS-" + headMedia + "/TB" : "";


            switch (clip.type) {
                case SCENE_3D:
                case VIDEO:
                case IMAGE:

//                    String speedCmd;
//                    if(clip.hasAnimatedProperties()) {
//                        speedCmd = getKeyframeFFmpegExpr(clip.keyframes.keyframes, clip, 0, EditingActivity.VideoProperties.ValueType.Speed);
//                    } else {
//                        speedCmd = String.valueOf(clip.videoProperties.getValue(EditingActivity.VideoProperties.ValueType.Speed));
//                    }


                    // 🖼️ Video/Image visual logic
                    // Transition extension: the transparent layer is as long as the clip with its early and late parts
                    filterComplex.append("[").append(inputLayerIndex).append(":v]")
                            .append("trim=duration=").append(headRoll + clip.duration + tailRoll).append(",")
                            .append("setpts=PTS-STARTPTS+").append(clip.startTime - headRoll).append("/TB").append(transparentLabel).append(";\n");
                    inputLayerIndex++;

                    int sourceInputIndex = inputLayerIndex;
                    inputLayerIndex++;

                    boolean hasVideoMask = false;
                    int maskInputIndex = -1;
                    if (clip.type == EditingActivity.ClipType.VIDEO && clip.removeBackground) {
                        String maskPath = clip.getCutoutPath(templateSettings.data.getProjectPath()) + ".mp4";
                        if (IOHelper.isFileExist(maskPath)) {
                            hasVideoMask = true;
                            maskInputIndex = inputLayerIndex;
                            inputLayerIndex++;
                        }
                    }

                    // Video can use start and end trim, but image cant, so we need to specify the trim for each type.
                    String trimFilter =
                            templateSettings.isTrimAllowed ?
                                    Constants.DEFAULT_TEMPLATE_TRIM_MARK(clipIndex) :
                                    clip.type == EditingActivity.ClipType.VIDEO ?
                                            "trim=start=" + (clip.startClipTrim - headMedia) + ":end=" + videoTrimEnd(clip, tailMedia) :
                                            "trim=duration=" + clip.duration;

                    // First we declared the stream of video
                    if (hasVideoMask) {
                        filterComplex.append("[").append(sourceInputIndex).append(":v]").append(trimFilter).append(",setpts=PTS-STARTPTS[v-raw-").append(clipIndex).append("];\n")
                                     .append("[").append(maskInputIndex).append(":v]").append(trimFilter).append(",setpts=PTS-STARTPTS[v-mask-").append(clipIndex).append("];\n")
                                     .append("[v-raw-").append(clipIndex).append("][v-mask-").append(clipIndex).append("]alphamerge,");
                    } else {
                        filterComplex.append("[").append(sourceInputIndex).append(":v]").append(trimFilter).append(",");
                        if (!templateSettings.isTemplateCommand && !templateSettings.isTrimAllowed)
                            filterComplex.append(fastClipSelect(clip, (int) templateSettings.settings.getFrameRate()));
                    }


                    if (!templateSettings.isTemplateCommand) filterComplex.append(gradeFilters(clip));

                    // Let simulating 4 keyframe type in opacity for example:
                    // K #1: 1 at 1s
                    // K #2: 0 at 2s
                    // K #3: 0 at 3s
                    // K #4: 1 at 4s
                    // Kinda like --\_/--   (\ and _ and / are actually 3 lines created from 4 points)

                    // gte(t,5)*lte(t,10)
                    //colorchannelmixer=aa='if(gte(t,1)*lte(t,2), exp(-0.5*(t-3)), if(gte(t,2)*lte(t,3), 0, if(gte(t,3)*lte(t,4)), 1-exp(-1*t), 1))'


                    // Detect keyframe after which we write our expr compilation
                    // In this first if expr: We process scaleX, scaleY, rot, opacity, speed
                    if (clip.hasAnimatedProperties()) {


                        String scaleXExpr = getKeyframeFFmpegExpr(clip.keyframes.keyframes, clip, 0, EditingActivity.VideoProperties.ValueType.ScaleX);
                        String scaleYExpr = getKeyframeFFmpegExpr(clip.keyframes.keyframes, clip, 0, EditingActivity.VideoProperties.ValueType.ScaleY);


                        String opacityExpr = getKeyframeFFmpegExpr(clip.keyframes.keyframes, clip, 0, EditingActivity.VideoProperties.ValueType.Opacity);
                        String speedExpr = getKeyframeFFmpegExpr(clip.keyframes.keyframes, clip, 0, EditingActivity.VideoProperties.ValueType.Speed);

                        String rotationExpr = getKeyframeFFmpegExpr(clip.keyframes.keyframes, clip, 0, EditingActivity.VideoProperties.ValueType.RotInRadians);

                        String hueExpr = getKeyframeFFmpegExpr(clip.keyframes.keyframes, clip, 0, EditingActivity.VideoProperties.ValueType.Hue);
                        String saturationExpr = getKeyframeFFmpegExpr(clip.keyframes.keyframes, clip, 0, EditingActivity.VideoProperties.ValueType.Saturation);
                        String brightnessExpr = getKeyframeFFmpegExpr(clip.keyframes.keyframes, clip, 0, EditingActivity.VideoProperties.ValueType.Brightness);
                        String temperatureExpr = getKeyframeFFmpegExpr(clip.keyframes.keyframes, clip, 0, EditingActivity.VideoProperties.ValueType.Temperature);

//                        String scaleXCmd = templateSettings.settings.isStretchToFull() ?
//                                String.valueOf(templateSettings.settings.getRenderVideoWidth(templateSettings.isTemplateCommand)) :
//                                "iw*" + clip.videoProperties.getValue(EditingActivity.VideoProperties.ValueType.ScaleX);
//                        String scaleYCmd = templateSettings.settings.isStretchToFull() ?
//                                String.valueOf(templateSettings.settings.getRenderVideoHeight(templateSettings.isTemplateCommand)) :
//                                "ih*" + clip.videoProperties.getValue(EditingActivity.VideoProperties.ValueType.ScaleY);

                        // Perspective: on the clip's own picture, before it is scaled and turned. Its frame then already has the clip's size.
                        final String perspective = perspectiveStage(clip, templateSettings.settings, headMedia, tailMedia, true);
                        String scaleXStretchExpr = (templateSettings.settings.isStretchToFull() && perspective.isEmpty() ?
                                String.valueOf(templateSettings.settings.getRenderVideoWidth(templateSettings.isTemplateCommand)) :
                                "iw") + "*" + scaleXExpr;
                        String scaleYStretchExpr = (templateSettings.settings.isStretchToFull() && perspective.isEmpty() ?
                                String.valueOf(templateSettings.settings.getRenderVideoHeight(templateSettings.isTemplateCommand)) :
                                "ih") + "*" + scaleYExpr;
//
//                        String scaleZoompan = templateSettings.settings.isStretchToFull() ? ":s=" + scaleXCmd + "x" + scaleYCmd : "";

                        filterComplex
                                .append(speedAndShift(clip, speedExpr, templateSettings.settings.getFrameRate())).append(headShift).append(",")
                                .append(frameCut(clip, templateSettings.settings.isStretchToFull())).append(perspective)
                                .append("scale=w='").append(scaleXStretchExpr).append("':h='").append(scaleYStretchExpr).append("':eval=frame,")
//                                .append("pad=width=").append("'iw'").append(":height=").append("'ih'").append(":x=-1:y=-1:color=black:eval=frame,")
//                                .append("pad=width=max(iw\\,ih*(16/9)):height=ow/(16/9):x=(ow-iw)/2:y=(oh-ih)/2:eval=frame,")
                                //.append("crop=iw:ih:(iw-ow)/2:(ih-oh)/2,")
                                //.append("scale=").append(clip.width).append(":").append(clip.height).append(",")
                                .append("rotate='").append(rotationExpr).append("':ow=rotw('").append(rotationExpr).append("'):oh=roth('").append(rotationExpr).append("')")
                                // TODO: FillColor is not applied yet. Add FillColor to each clip as "Background Fill Color".
                                .append(":fillcolor=0x00000000").append(",")
                                .append("hue=h='").append(hueExpr)
                                .append("':s='").append(saturationExpr)
                                .append("':b='").append(brightnessExpr).append("',")
                                .append("colortemperature=temperature='").append(clip.videoProperties.getValue(EditingActivity.VideoProperties.ValueType.Temperature)).append("',")
                               // .append("zoompan=z=zoom*'").append(scaleXExpr).append("':d=1:x='iw/2-(iw/zoom/2)':y='ih/2-(ih/zoom/2)'").append(scaleZoompan).append(",")
                                // TODO: Use geq is super slow. Research a better way, like only render affected frame.
                                .append("format=yuva420p,geq=r='r(X,Y)':a='alpha(X,Y)*").append(opacityExpr).append("',");
                    } else {
                        // If possible then merge the keyframe to clip
                        clip.mergingVideoPropertiesFromSingleKeyframe();

                        // Optical flow / motion blur (the Motion panel): "" for every clip without them, so nothing changes for those.
                        final String speedValue = String.valueOf(clip.videoProperties.getValue(EditingActivity.VideoProperties.ValueType.Speed));
                        final String motionHead = motionHead(clip, speedValue, templateSettings.settings.getFrameRate());

                        // FFmpeg uses radians rotation, so...
                        double radiansRotation = clip.videoProperties.getValue(EditingActivity.VideoProperties.ValueType.RotInRadians);
                        // And then add to filterComplex no matter
                        // the clip has merge or there are no keyframe to combine

                        final String perspective = perspectiveStage(clip, templateSettings.settings, headMedia, tailMedia, false);
                        String scaleXCmd = (templateSettings.settings.isStretchToFull() && perspective.isEmpty() ?
                                String.valueOf(templateSettings.settings.getRenderVideoWidth(templateSettings.isTemplateCommand)) :
                                "iw") + "*" + clip.videoProperties.getValue(EditingActivity.VideoProperties.ValueType.ScaleX);
                        String scaleYCmd = (templateSettings.settings.isStretchToFull() && perspective.isEmpty() ?
                                String.valueOf(templateSettings.settings.getRenderVideoHeight(templateSettings.isTemplateCommand)) :
                                "ih") + "*" + clip.videoProperties.getValue(EditingActivity.VideoProperties.ValueType.ScaleY);
                        filterComplex.append(motionHead).append(frameCut(clip, templateSettings.settings.isStretchToFull())).append(perspective).append("scale=").append(scaleXCmd).append(":").append(scaleYCmd).append(",")                                //.append("scale=").append(clip.width).append(":").append(clip.height).append(",")
                                .append("rotate=").append(radiansRotation).append(":ow=rotw(").append(radiansRotation).append("):oh=roth(").append(radiansRotation).append(")")
                                .append(":fillcolor=0x00000000").append(",")
                                .append("hue=h=").append(clip.videoProperties.getValue(EditingActivity.VideoProperties.ValueType.Hue))
                                .append(":s=").append(clip.videoProperties.getValue(EditingActivity.VideoProperties.ValueType.Saturation))
                                .append(":b=").append(clip.videoProperties.getValue(EditingActivity.VideoProperties.ValueType.Brightness)).append(",")
                                .append("colortemperature=temperature=").append(clip.videoProperties.getValue(EditingActivity.VideoProperties.ValueType.Temperature)).append(",")
                                .append("format=yuva420p,colorchannelmixer=aa=").append(clip.videoProperties.getValue(EditingActivity.VideoProperties.ValueType.Opacity)).append(",")
                                .append(motionHead.isEmpty()
                                        ? "setpts='(PTS-STARTPTS)/" + speedValue + "+" + clip.startTime + "/TB'"
                                        : "setpts=PTS+" + clip.startTime + "/TB").append(headShift).append(",");
                    }


                    filterComplex
                            // Transition extension: If there has freeze frames, then this line will handle it.
                            .append(headFreeze > 0f ? "fps=" + templateSettings.settings.getFrameRate() + ",tpad=start_mode=clone:start_duration=" + headFreeze
                                    + ",setpts=PTS-" + headFreeze + "/TB," : "")
                            .append("tpad=stop_mode=clone:stop_duration=").append(tailFreeze);

                    // TODO: Dynamic Ffmpeg command for transition, with custom resource.
                    //  Deliver with .zip pack, upload transition API, contains .gif for display.
                    //  which FFmpeg does support.
                    //  For now it's hardcoded.
                    // 🎬 In / Out animations. Data-driven: the ids in clip.inAnimation / clip.outAnimation are
                    // looked up in ClipAnimationLoader and ClipAnimationFFmpeg turns them into filters (eq / hue /
                    // opacity + blur slices / perspective) plus overlay offset terms. Channels FFmpeg can't do
                    // (scale, rotation, temperature) are left out - see getUnsupportedAnimationFeatures.
                    ClipAnimationAssets.loadAll(context); // no-op after the first call
                    ClipAnimation inAnim = ClipAnimationLoader.get(clip.inAnimation == null ? null : clip.inAnimation.type, ClipAnimation.Direction.IN);
                    ClipAnimation outAnim = ClipAnimation.outBeside(inAnim, ClipAnimationLoader.get(clip.outAnimation == null ? null : clip.outAnimation.type, ClipAnimation.Direction.OUT));
                    // Blur sigma is a fraction of the width of the picture being blurred (same as the OpenGL
                    // path, which blurs a canvas-sized layer): the clip's own width here.
                    int animBlurWidth = templateSettings.settings.isStretchToFull()
                            ? templateSettings.settings.getVideoWidth()
                            : Math.max(1, Math.round(clip.width
                            * clip.videoProperties.getValue(EditingActivity.VideoProperties.ValueType.ScaleX)));
                    ClipAnimationFFmpeg.Plan animPlan = ClipAnimationFFmpeg.plan(
                            inAnim, clip.inAnimation == null ? 0f : ClipAnimation.inSeconds(inAnim, clip.inAnimation.duration, clip.duration),
                            outAnim, clip.outAnimation == null ? 0f : clip.outAnimation.duration,
                            clip.startTime, clip.duration, templateSettings.settings.getFrameRate(), animBlurWidth,
                            templateSettings.settings.getVideoWidth(), templateSettings.settings.getVideoHeight(), headRoll);
                    filterComplex.append(animPlan.filters);

                    filterComplex.append(clipLabel).append(";\n");
                    // TODO: For robust speed control
                    //'
                    //    if(between(T,0,1.5),
                    //       (PTS-STARTPTS)/(1+exp(-k*(T-0.75))),
                    //       if(between(T,1.5,3.5),
                    //          (PTS-STARTPTS)/2,
                    //          (PTS-STARTPTS)/(1+exp(-k*(5-T))))
                    //    ) + 3/TB
                    //'


                    // Transition extension: shown for the early and late parts as well
                    filterComplex.append(transparentLabel).append(clipLabel);

                    // In this second if expr: We process posX, posY (+ pivot compensation)
                    // PosX/PosY is the clip's UNSCALED, unrotated top-left corner. Scale and rotation
                    // happen around the pivot (same math as OpenGLEdit.buildClipMvp), so we place the
                    // rotated bounding box by its center: center - overlay_w/2, center - overlay_h/2.
                    boolean animated = clip.hasAnimatedProperties();
                    EditingActivity.VideoProperties.ValueType[] pivotTypes = {
                            EditingActivity.VideoProperties.ValueType.PosX,
                            EditingActivity.VideoProperties.ValueType.PosY,
                            EditingActivity.VideoProperties.ValueType.PivotX,
                            EditingActivity.VideoProperties.ValueType.PivotY,
                            EditingActivity.VideoProperties.ValueType.ScaleX,
                            EditingActivity.VideoProperties.ValueType.ScaleY,
                            EditingActivity.VideoProperties.ValueType.RotInRadians
                    };
                    String[] v = new String[pivotTypes.length];
                    for (int i = 0; i < pivotTypes.length; i++) {
                        // Wrapped in parentheses: keyframe exprs are sums/ifs, not atoms.
                        v[i] = "(" + (animated ?
                                getKeyframeFFmpegExpr(clip.keyframes.keyframes, clip, 0, pivotTypes[i]) :
                                String.valueOf(clip.videoProperties.getValue(pivotTypes[i]))) + ")";
                    }
                    String posXExpr = v[0], posYExpr = v[1], pivotXExpr = v[2], pivotYExpr = v[3];
                    String scaleXOverlayExpr = v[4], scaleYOverlayExpr = v[5], rotOverlayExpr = v[6];

                    // Base size that ScaleX/ScaleY multiplies against (same as the scale filter above).
                    String baseWExpr = templateSettings.settings.isStretchToFull() ?
                            String.valueOf(templateSettings.settings.getRenderVideoWidth(templateSettings.isTemplateCommand)) :
                            String.valueOf(clip.width);
                    String baseHExpr = templateSettings.settings.isStretchToFull() ?
                            String.valueOf(templateSettings.settings.getRenderVideoHeight(templateSettings.isTemplateCommand)) :
                            String.valueOf(clip.height);

                    // Vector from the pivot to the center of the scaled clip, rotated about the pivot.
                    String toCenterX = "((0.5-" + pivotXExpr + ")*" + baseWExpr + "*" + scaleXOverlayExpr + ")";
                    String toCenterY = "((0.5-" + pivotYExpr + ")*" + baseHExpr + "*" + scaleYOverlayExpr + ")";
                    String centerXExpr = "(" + posXExpr + "+" + pivotXExpr + "*" + baseWExpr
                            + "+" + toCenterX + "*cos" + rotOverlayExpr + "-" + toCenterY + "*sin" + rotOverlayExpr + ")";
                    String centerYExpr = "(" + posYExpr + "+" + pivotYExpr + "*" + baseHExpr
                            + "+" + toCenterX + "*sin" + rotOverlayExpr + "+" + toCenterY + "*cos" + rotOverlayExpr + ")";

                    // animPlan.offset*Pixels are "" or "+<expr of t>": the in/out animations' offsetX / offsetY.
                    filterComplex.append("overlay='").append(centerXExpr).append(animPlan.offsetXPixels).append("-overlay_w/2'")
                            .append(":'").append(centerYExpr).append(animPlan.offsetYPixels).append("-overlay_h/2'");



                    StringBuilder additionCmd = new StringBuilder();
                    if(clip.additionalFFmpegCommand != null) {
                        if(!clip.additionalFFmpegCommand.isEmpty()) {
                            additionCmd.append("[").append(inputMediaIndex).append("-add];")
                                    .append("[").append(inputMediaIndex).append("-add]")
                                    .append(clip.additionalFFmpegCommand);
                        }
                    }


                    filterComplex.append(":enable='").append(
                                    getConditionThree(
                                            "t",
                                            String.valueOf(clip.startTime - headRoll),
                                            String.valueOf(clip.startTime + clip.duration + tailRoll),
                                            "~")
                            ).append("'").append(",")
                            .append("fps=").append(templateSettings.settings.getFrameRate())
                            // fps repeats the last picture up to where the source ended; cut that off, or the reversed clip would open with it.
                            .append(clip.isReverse() ? ",trim=end=" + String.format(java.util.Locale.US, "%.5f",
                                    clip.startTime + clip.duration + tailRoll - 0.25f / templateSettings.settings.getFrameRate()) + ",reverse" : "")
                            .append(clip.isReverse() && (headRoll > 0f || tailRoll > 0f) ? ",setpts=PTS-STARTPTS+" + (clip.startTime - preRoll) + "/TB" : "")
                            .append(additionCmd)
                            .append(outputLabel).append(";\n");


                    // TODO: In the future, before store the tag here, user can import preset (keyframes pack)
                    //  and apply to the clip, keyframe pack will contains almost all the keyframe that we can
                    //  modify in the app. The keyframe that user edit will render first, then the preset.
                    //  so next time when I have time, and if user is apply a preset to a clip
                    //  (for that we can check if the clip has Preset available. Preset is a class that contains
                    //  custom keyframe for import/export) then it will appent to the render system like this
                    //  [preset]scale...[outputLabel]
                    //  the above outputLabel is set to the preset first, then the preset apply the keyframe edit
                    //  just like how we apply the normal keyframe, after that we can output the outputLabel as normal
                    //  .
                    //  And as a side quest, make a Preset Menu that load from network and sort with 3 state in the dropdown
                    //  Most Favorite, Newest, Most Used

                    tags.storeTag(clip, outputLabel);
                    break;
                case TEXT:
                    filterComplex.append("[").append(inputLayerIndex).append(":v]")
                            .append("trim=duration=").append(preRoll + clip.duration + postRoll).append(",")
                            .append("setpts=PTS-STARTPTS+").append(clip.startTime - preRoll).append("/TB").append(transparentLabel).append(";\n");

                    String textXExpr = clip.hasAnimatedProperties() ?
                            getKeyframeFFmpegExpr(clip.keyframes.keyframes, clip, 0, EditingActivity.VideoProperties.ValueType.PosX) :
                            String.valueOf(clip.videoProperties.getValue(EditingActivity.VideoProperties.ValueType.PosX));
                    String textYExpr = clip.hasAnimatedProperties() ?
                            getKeyframeFFmpegExpr(clip.keyframes.keyframes, clip, 0, EditingActivity.VideoProperties.ValueType.PosY) :
                            String.valueOf(clip.videoProperties.getValue(EditingActivity.VideoProperties.ValueType.PosY));

                    filterComplex.append(transparentLabel)
                            .append("drawtext=").append("fontfile='").append(textFontFile(clip)).append("'")
                            .append(":fontsize=").append(textFontSize(clip))
                            .append(":fontcolor=").append(TextStyle.toFfmpegColor(textStyleOf(clip).colorArgb))
                            .append(textStyleOf(clip).outlineWidth > 0f
                                    ? ":borderw=" + textStyleOf(clip).outlineWidth + ":bordercolor=" + TextStyle.toFfmpegColor(textStyleOf(clip).outlineColorArgb)
                                    : "")
                            .append(":text='").append(clip.textContent.replace(":", "\\:").replace("'", "\\'"))
                            .append("':x=").append("(w-text_w)/2 + ").append(textPivotShift(clip, true)).append(" + ").append(textXExpr)
                            .append(":y=").append("(h-text_h)/2 + ").append(textPivotShift(clip, false)).append(" + ").append(textYExpr)
                            .append(":enable='").append(getConditionThree("t", String.valueOf(clip.startTime), String.valueOf(clip.startTime + clip.duration), "~")).append("'").append(",")
                            .append("fps=").append(templateSettings.settings.getFrameRate())
                            .append(outputLabel).append(";\n");

                    tags.storeTag(clip, outputLabel);
                    break;

                case AUDIO:
                    // A muted track gives no sound to the export (the preview agrees). Its input stays, unused.
                    if (isTrackMuted(templateSettings, clip)) break;
                    // 🎵 Pure audio clip logic
                    int delayMs = (int) (clip.startTime * 1000);
                    // At a speed other than 1 the source the clip consumes is cut and played at that speed first (as Desktop does,
                    // see AudioSpeedGraph); at speed 1 it is the plain atrim, exactly as before.
                    final String speedLabel = "[asp" + audioClipCount + "]";
                    final String speedStatements = AudioSpeedGraph.statements(
                            "[" + inputLayerIndex + ":a]", speedLabel, "asp" + audioClipCount, clip.startClipTrim,
                            clip.timeMapSnapshot(), clip.duration, AudioFx.pitch(clip), AudioFx.adjustPitch(clip),
                            AudioFx.pitchKeyed(clip) ? (t -> AudioFx.pitchAt(clip, (float) (clip.startTime + t))) : null);
                    if (speedStatements != null) filterComplex.append(speedStatements).append(speedLabel);
                    else filterComplex.append("[").append(inputLayerIndex).append(":a]")
                            .append("atrim=start=").append(clip.startClipTrim).append(":end=").append(clip.startClipTrim + clip.duration).append(",");
                    // A reversed clip turns its used range round FIRST, so ducking, effects, fades and the delay work in the clip's own
                    // time (as the preview). Reversing at the end put the sound at the start of the video and mirrored the fades.
                    if (clip.isReverse()) filterComplex.append("areverse,");
                    filterComplex
                            .append(AudioFx.voiceStage(clip))
                            .append(duckStage(clip, templateSettings))
                            .append(AudioFx.ffmpegStage(clip))
                            .append("adelay=").append(delayMs).append("|").append(delayMs).append(",")
//                            .append("volume=").append(clip.getAudioVolume()).append(",")
                            .append("aformat=sample_fmts=s16").append(",")
                            .append("asetpts=N/SR/TB")   /* not PTS-STARTPTS: adelay's first block has no timestamp (FFmpeg 8), which lost the sound */
                            .append(audioLabel).append(";\n");

                    audioInputs.append(audioLabel);
                    audioClipCount++;
                    break;
            }

            // 🔊 Handle embedded audio in VIDEO
            if (clip.type == EditingActivity.ClipType.VIDEO && clip.isClipHasAudio() && !clip.isMute() && !isTrackMuted(templateSettings, clip)) {

                // The sound keeps to the clip's own range, as in the preview: only the picture shows early or late in a transition.
                int delayMs = (int) (clip.startTime * 1000);
                // Note: and the video input index might have shifted if there was a mask,
                // but audio is always in the original video input (sourceInputIndex).
                // Wait, I need to check if sourceInputIndex is available here.
                // It was defined inside the switch block. I should move it out or use the logic.

                int effectiveSourceInputIndex = cleanedVideoSound.containsKey(clip) ? inputLayerIndex++ : (clip.type == EditingActivity.ClipType.VIDEO && clip.removeBackground) ?
                    (inputLayerIndex - (IOHelper.isFileExist(clip.getCutoutPath(templateSettings.data.getProjectPath()) + ".mp4") ? 2 : 1)) :
                    (inputLayerIndex - 1);

                // At a speed other than 1 the source the clip consumes is cut and played at that speed first.
                // At speed 1: the plain atrim, exactly as before.
                final String videoSpeedLabel = "[asp" + audioClipCount + "]";
                final String videoSpeedStatements = AudioSpeedGraph.statements(
                        "[" + effectiveSourceInputIndex + ":a]", videoSpeedLabel, "asp" + audioClipCount, clip.startClipTrim,
                        clip.timeMapSnapshot(), clip.duration, AudioFx.pitch(clip), AudioFx.adjustPitch(clip),
                            AudioFx.pitchKeyed(clip) ? (t -> AudioFx.pitchAt(clip, (float) (clip.startTime + t))) : null);
                if (videoSpeedStatements != null) filterComplex.append(videoSpeedStatements).append(videoSpeedLabel);
                else filterComplex.append("[").append(effectiveSourceInputIndex).append(":a]")
                        .append("atrim=start=").append(clip.startClipTrim).append(":end=").append(clip.startClipTrim + clip.duration).append(",");
                if (clip.isReverse()) filterComplex.append("areverse,");   // first, as for audio clips above
                filterComplex
                        .append(AudioFx.voiceStage(clip))
                        .append(duckStage(clip, templateSettings))
                        .append(AudioFx.ffmpegStage(clip))
                        .append("adelay=").append(delayMs).append("|").append(delayMs).append(",")
//                        .append("volume=").append(clip.getAudioVolume()).append(",")
                        .append("aformat=sample_fmts=s16").append(",")
                        .append("asetpts=N/SR/TB")   /* not PTS-STARTPTS: adelay's first block has no timestamp (FFmpeg 8), which lost the sound */
                        .append(audioLabel).append(";\n");

                audioInputs.append(audioLabel);
                audioClipCount++;
            }

            switch (clip.type) {
                case VIDEO:
                case IMAGE:
                    // inputLayerIndex is already incremented accordingly inside the case
                    inputMediaIndex++;
                    break;
                case AUDIO:
                case TEXT:
                    inputLayerIndex++;
                    inputMediaIndex++;
                    break;
            }
        }

        // Use for previous full render
//        for (EditingActivity.Track track : templateSettings.timeline.tracks) {
//            List<EditingActivity.Clip> clipList = track.clips;
//            for (int i = 0; i < clipList.size() - 1; i++) {
//                EditingActivity.Clip clipA = clipList.get(i);
//                EditingActivity.Clip clipB = clipList.get(i + 1);
//
//                if (clipA.isClipTransitionAvailable())
//                    filterComplex.append(FXCommandEmitter.emitTransition(clipA, clipB, clipA.endTransition, tags));
//            }
//        }

        for (int i = 0; i < templateSettings.clips.length - 1; i++) {
            EditingActivity.Clip clipA = templateSettings.clips[i];
            EditingActivity.Clip clipB = templateSettings.clips[i + 1];

            if (clipA.isClipTransitionAvailable())
                filterComplex.append(FXCommandEmitter.emitTransition(clipA, clipB, clipA.endTransition, tags));

        }




        int layer = 0;
        FfmpegFilterComplexTags.FilterComplexInfo baseInfo = tags.useTag(baseTag);
        while(tags.tagsMapToUsableTagIndex.size() > 0)
        {
            EditingActivity.Clip clip = tags.tagsMapToUsableTagIndex.get(0).getKey();

            String prevOutputLabel = "[layer-" + (layer - 1 ) + "]";
            String outputLabel = "[layer-" + layer + "]";

            switch (clip.type) {
                case VIDEO:
                case IMAGE:
                case TEXT:
                    filterComplex.append((layer == 0 ? baseInfo.tag : (tags.useTag(prevOutputLabel).tag))).append(tags.useTag(clip).tag)
                            .append("overlay=")
                            .append("enable='").append(
                                    getConditionThree("t",
                                            String.valueOf(clip.startTime),
                                            String.valueOf(clip.startTime + clip.duration),
                                            "~")
                            ).append("'").append(outputLabel).append(";\n");

                    tags.storeTag(outputLabel);

                    layer++;
                    break;
            }
        }

        String finalTag = "";
        layer = 0;

        while(tags.usableTag.size() > 1)
        {
            String outputLabel = "[leftover-layer-" + layer + "]";
            finalTag = tags.usableTag.get(0);
            if(tags.usableTag.size() > 2)
            {
                String upperTag = tags.usableTag.get(1);
                tags.useTag(finalTag);
                tags.useTag(upperTag);
                filterComplex.append(finalTag).append(upperTag)
                        .append("overlay").append(outputLabel).append(";\n");
                tags.storeTag(outputLabel);
            }
            else break;
        }


        // 🔁 Mix audio if present
        if (audioClipCount > 0) {
            filterComplex.append(audioInputs)
                    .append("amix=inputs=").append(audioClipCount).append(":dropout_transition=0:normalize=0").append("[aout];\n");
            audioMaps.append("-map \"[aout]\" ");
        } else {
            audioMaps.append("-an "); // 🧘 No audio at all
        }

        // Available when the track has at least 1 video
        // Null when there are no video in the track
        FfmpegFilterComplexTags.FilterComplexInfo mapTag = tags.useTag(0);

        // If it was template then insert the mark.
        String outputStr =
                templateSettings.isTemplateCommand ? Constants.DEFAULT_TEMPLATE_CLIP_EXPORT_MARK :
                        IOHelper.CombinePath(templateSettings.data.getProjectPath(),
                                templateSettings.audioOnly ? "opengl_audio_only_tmp.m4a" :
                                        (templateSettings.isFinal ? "" : (templateSettings.renderingIndex + "_")) + Constants.DEFAULT_EXPORT_CLIP_FILENAME);

        // audioOnly: keep ONLY the audio statements ("[N:a]...[audio-X];" per clip
        // plus the final amix -> [aout]). Every audio statement is self-contained,
        // so dropping the video statements leaves a valid graph with no dangling
        // video outputs and no video decoding at all. (Caller must not request
        // audioOnly for a timeline with no audio clips - the graph would be empty.)
        String graphText = filterComplex.toString();
        if (templateSettings.audioOnly) {
            // Walk back from [aout] (AudioGraphSlicer): a clip at another speed is "[N:a]...[aspK];" then "[aspK]...[audio-X];",
            // and the old "keep what starts with [N:a]" rule below dropped the second one, leaving [audio-X] undefined.
            String sliced = AudioGraphSlicer.slice(graphText, "[aout]");
            if (!sliced.isEmpty()) {
                graphText = sliced;
            } else {
                StringBuilder audioGraph = new StringBuilder();
                for (String statement : graphText.split(";\n")) {
                    String trimmed = statement.trim();
                    if (trimmed.matches("(?s)^\\[\\d+:a\\].*") || trimmed.contains("[aout]")) {
                        audioGraph.append(trimmed).append(";\n");
                    }
                }
                graphText = audioGraph.toString();
            }
        }
        cmd.append("-filter_complex \"").append(graphText).append("\" ");

        if (templateSettings.audioOnly) {
            // No video map at all -- mapTag/video filter nodes exist in the
            // graph text above but are never referenced by an output, so
            // FFmpeg's filtergraph optimizer skips running them.
            cmd.append(audioMaps).append("-vn ");
        } else {
            cmd.append("-map \"").append((mapTag != null ? mapTag.tag : "[base]")).append("\" ")
                    .append(audioMaps);
            // A sped up clip's stream still "ends" at its source's time, and the fps filter repeats the last picture up to there
            // (a 480x clip of 9.5 s would go on for 4560 s), so the length is said here.
            if (!templateSettings.isTemplateCommand) {
                cmd.append(" -t ").append(String.format(java.util.Locale.US, "%.6f", templateSettings.timeline.duration));
            }
        }
        cmd.append(" -threads 0");

        if (templateSettings.audioOnly) {
            cmd.append(" -c:a aac");
        } else if (templateSettings.settings.isUseHardwareAccel()) {
            cmd.append(" -c:v h264_" + hardwareAcceleratedName)
               .append(" -b:v ").append(templateSettings.settings.getBitrate()).append("M");
        } else {
            cmd.append(" -c:v libopenh264 -preset ").append(templateSettings.settings.getPreset())
               .append(" -tune ").append(templateSettings.settings.getTune())
               .append(" -crf ").append(templateSettings.settings.getCRF());
        }
        cmd.append(" -y ").append("\"")
                .append(outputStr)
                .append("\"");

        return cmd.toString();
    }
    /**
     * Human-readable list of clip animations (or parts of them) the FFmpeg export will NOT reproduce:
     * an animation id that isn't installed, or channels FFmpeg can't express (see
     * ClipAnimationFFmpeg.SUPPORTED). Empty = the FFmpeg export plays every animation in full.
     * The OpenGL export supports every channel (see OpenGLEdit.animationFrame).
     */
    // ---- TEXT clips: style, scale and pivot, so the drawtext export lands where the GL preview/export does ----

    private static TextStyle textStyleOf(EditingActivity.Clip clip) {
        return clip.textStyle != null ? clip.textStyle : TextStyle.DEFAULT;
    }

    /** Font file for drawtext: the style's own font if it exists, else the same DroidSans the GL path defaults to. */
    private static String textFontFile(EditingActivity.Clip clip) {
        TextStyle style = textStyleOf(clip);
        String path = TextRasterizer.resolveFont(style);
        if (path == null) {
            // drawtext has no bold switch: with the default font, use its bold face when the device has one.
            if (style.bold && new java.io.File("/system/fonts/DroidSans-Bold.ttf").isFile()) return "/system/fonts/DroidSans-Bold.ttf";
            return "/system/fonts/DroidSans.ttf";
        }
        return path.replace("\\", "/").replace(":", "\\:").replace("'", "\\'");
    }

    /** The clip's static ScaleY (drawtext can't rotate or scale, so scale is folded into the font size); 1 when unset. */
    private static float textScale(EditingActivity.Clip clip) {
        float s = clip.videoProperties.getValue(EditingActivity.VideoProperties.ValueType.ScaleY);
        return s > 0f ? s : 1f;
    }

    private static int textFontSize(EditingActivity.Clip clip) {
        return Math.max(1, Math.round(clip.fontSize * textScale(clip)));
    }

    /**
     * The GL path scales text about the clip's pivot (default top-left), drawtext's fontsize grows it about
     * its centre. This is the x / y shift, as a number times text_w / text_h, that makes the two land
     * on the same spot: (pivot - 0.5) * (1 - s) / s, from top-left = centred origin + pivot*w*(1 - s).
     */
    private static String textPivotShift(EditingActivity.Clip clip, boolean horizontal) {
        float s = textScale(clip);
        float pivot = clip.videoProperties.getValue(horizontal
                ? EditingActivity.VideoProperties.ValueType.PivotX
                : EditingActivity.VideoProperties.ValueType.PivotY);
        float k = (pivot - 0.5f) * (1f - s) / s;
        return "(" + String.format(java.util.Locale.US, "%.5f", k) + ")*" + (horizontal ? "text_w" : "text_h");
    }

    /** How many sub-frames per project frame the FFmpeg motion blur works with (more = smoother streaks, much slower). */
    private static final int BLUR_SUBFRAMES = 4;
    /** FFmpeg repeats the blend at most this many times for the clip's Speed setting. */
    private static final int BLUR_MAX_REPEATS = 4;

    /** From this speed on the frames no output frame shows are dropped before the filters ({@link #fastClipSelect}). */
    private static final double FAST_CLIP_SPEED = 4.0;

    /**
     * How many source seconds one output frame moves on in a fast clip (the slowest part of a speed curve counts), or 0 when the
     * clip needs all of its frames: it isn't fast, or its in-between frames are used (optical flow, motion blur, a background mask).
     */
    private static double fastClipStep(EditingActivity.Clip clip, int projectFps) {
        if (clip.type != EditingActivity.ClipType.VIDEO || projectFps <= 0 || clip.removeBackground || clip.hasOpticalFlow()
                || !motionBlurFilters(clip, projectFps).isEmpty()) return 0;
        ClipTimeMap map = clip.timeMapSnapshot();
        double slowest = map.speedAt(0);
        if (!map.isConstant()) for (int i = 1; i <= 200; i++) slowest = Math.min(slowest, map.speedAt(clip.duration * i / 200.0));
        return slowest < FAST_CLIP_SPEED ? 0 : slowest / projectFps;
    }

    /**
     * {@code select=...,} for a fast clip, else "". At 480x one source frame in 480 is shown; without this every one of them went
     * through the scale, rotate and color filters first. Constant speed: the first frame of each step stays and is stamped with the
     * step's own time, because the overlay shows the last frame stamped at or before the output frame's time (a keyframe a little
     * after it would come one output frame late). A speed curve keeps four frames per step of its slowest part, as they are.
     */
    private static String fastClipSelect(EditingActivity.Clip clip, int projectFps) {
        double step = fastClipStep(clip, projectFps);
        if (step <= 0) return "";
        boolean constant = clip.timeMapSnapshot().isConstant();
        if (!constant) step /= 4;
        String length = String.format(java.util.Locale.US, "%.9f", step);
        // 2 ms of slack: an mkv's times are rounded to milliseconds
        String at = "floor((%s-" + clip.startClipTrim + "+0.002)/" + length + ")";
        String select = "select='isnan(prev_selected_t)+gt(" + at.replace("%s", "t") + "," + at.replace("%s", "prev_selected_t") + ")',";
        return constant ? select + "setpts='(" + clip.startClipTrim + "+" + at.replace("%s", "T") + "*" + length + ")/TB'," : select;
    }

    /**
     * The input option that decodes keyframes only, for a clip so fast that they are dense enough: an output frame moves on a
     * second or more and a keyframe comes at least four times as often, so it is a quarter of an output frame off at most (the
     * OpenGL engine's rule too, see OpenGLEditNative). "" when the clip needs the frames in between.
     */
    private static String keyframesOnlyOption(Context context, EditingActivity.Clip clip, String path, int projectFps) {
        double step = fastClipStep(clip, projectFps);
        if (step <= 0 || step < com.vanvatcorporation.doubleclips.helper.FastSpeedup.minStep(context, projectFps) - 1e-6) return "";
        double from = clip.startClipTrim, to = from + clip.timeMapSnapshot().sourceOffset(clip.duration);
        return longestKeyframeGap(path, from, to) <= step / 4 ? "-skip_frame:v nokey " : "";
    }

    /**
     * The longest stretch without a keyframe found between two times of a video, in seconds. Only looked at in 24 places: reading a
     * long recording's whole index through MediaExtractor would take too long. Infinity when it can't be told.
     */
    private static double longestKeyframeGap(String path, double from, double to) {
        android.media.MediaExtractor extractor = new android.media.MediaExtractor();
        try {
            extractor.setDataSource(path);
            int track = com.vanvatcorporation.doubleclips.utils.MediaCompat.selectVideoTrack(extractor);
            if (track < 0) return Double.POSITIVE_INFINITY;
            extractor.selectTrack(track);
            double longest = 0;
            for (int i = 0; i < 24; i++) {
                long at = (long) ((from + (to - from) * i / 24.0) * 1_000_000.0);
                extractor.seekTo(at, android.media.MediaExtractor.SEEK_TO_PREVIOUS_SYNC);
                long before = extractor.getSampleTime();
                extractor.seekTo(at + 1, android.media.MediaExtractor.SEEK_TO_NEXT_SYNC);
                long after = extractor.getSampleTime();
                if (before < 0) return Double.POSITIVE_INFINITY;
                // none after: the gap runs to the end of what is used
                longest = Math.max(longest, after > before ? (after - before) / 1_000_000.0 : to - before / 1_000_000.0);
            }
            return longest;
        } catch (java.io.IOException | RuntimeException e) {
            return Double.POSITIVE_INFINITY;
        } finally {
            extractor.release();
        }
    }

    /**
     * The clip's perspective ({@link Perspective#ffmpegStage}). A keyframed one is worked out frame by frame, so the stream is brought to the
     * project's frame rate first; its first frame then shows {@code headMedia} seconds before the clip starts.
     */
    private static String perspectiveStage(EditingActivity.Clip clip, EditingActivity.VideoSettings settings, float headMedia, float tailMedia, boolean keyed) {
        int w = settings.isStretchToFull() || clip.width <= 0 ? settings.getVideoWidth() : clip.width;
        int h = settings.isStretchToFull() || clip.height <= 0 ? settings.getVideoHeight() : clip.height;
        List<float[]> frames = new ArrayList<>();
        boolean moves = false;
        if (keyed) for (EditingActivity.VideoProperties.ValueType type : EditingActivity.VideoProperties.ValueType.PERSPECTIVE) moves |= clip.keyframes.isAnimated(type);
        if (!moves) {
            frames.add(clip.videoProperties.perspective());
            return Perspective.ffmpegStage(frames, w, h);
        }
        float rate = settings.getFrameRate();
        int count = Math.max(2, (int) Math.ceil((headMedia + clip.duration + tailMedia) * rate) + 1);
        for (int n = 0; n < count; n++) {
            float t = Math.max(clip.startTime, Math.min(clip.startTime + clip.duration, clip.startTime - headMedia + n / rate));
            float[] c = new float[8];
            int i = 0;
            for (EditingActivity.VideoProperties.ValueType type : EditingActivity.VideoProperties.ValueType.PERSPECTIVE) c[i++] = clip.keyframes.getValueAtTime(clip, t, type);
            frames.add(c);
        }
        String stage = Perspective.ffmpegStage(frames, w, h);
        return stage.isEmpty() ? "" : "fps=" + settings.getFrameRate() + "," + stage;
    }

    /**
     * The clip's crop, and the cut to its frame when a template gave it one of another shape ({@link CropBox}, {@link FrameFill}); "" when
     * there is nothing to cut. Keyframes of the crop are not followed here: the clip's own numbers are used for its whole length.
     */
    private static String frameCut(EditingActivity.Clip clip, boolean stretchToFull) {
        EditingActivity.VideoProperties p = clip.videoProperties;
        boolean cut = clip.mediaWidth > 0 && clip.mediaHeight > 0;
        if (stretchToFull || clip.width <= 0 || clip.height <= 0 || (!cut && !p.hasCrop())) return "";
        CropBox b = CropBox.of(FrameFill.pictureAspect(clip), 1, FrameFill.of(clip), p.valueCropZoom, p.valueCropRatio, p.valueCropRot, p.valueCropPanX, p.valueCropPanY);
        float[] w = b.window();
        int boxW = w[6] >= 1f ? clip.width : Math.max(2, Math.round(clip.width * w[6] / 2f) * 2), boxH = w[7] >= 1f ? clip.height : Math.max(2, Math.round(clip.height * w[7] / 2f) * 2);
        StringBuilder out = new StringBuilder();
        if (b.rot == 0) {
            out.append(String.format(java.util.Locale.ROOT, "crop=w=iw*%.5f:h=ih*%.5f:x=iw*%.5f:y=ih*%.5f,",
                    b.w / b.pw, b.h / b.ph, (b.cx - b.w / 2) / b.pw, (b.cy - b.h / 2) / b.ph));
        } else {
            double[] tl = b.point(-1, -1), tr = b.point(1, -1), bl = b.point(-1, 1), br = b.point(1, 1);
            out.append(String.format(java.util.Locale.ROOT, "perspective=x0=W*%.5f:y0=H*%.5f:x1=W*%.5f:y1=H*%.5f:x2=W*%.5f:y2=H*%.5f:x3=W*%.5f:y3=H*%.5f:sense=source,",
                    tl[0] / b.pw, tl[1] / b.ph, tr[0] / b.pw, tr[1] / b.ph, bl[0] / b.pw, bl[1] / b.ph, br[0] / b.pw, br[1] / b.ph));
        }
        out.append("scale=").append(boxW).append(":").append(boxH).append(",");
        if (boxW < clip.width || boxH < clip.height) {   // a box of another shape: nothing beside it
            out.append("format=yuva420p,pad=").append(Math.max(boxW, clip.width)).append(":").append(Math.max(boxH, clip.height)).append(":(ow-iw)/2:(oh-ih)/2:color=black@0,");
        }
        return out.append("setsar=1,").toString();
    }

    /**
     * The speed + "start on the timeline" step of a video clip's filter chain (the animated-speed branch). Normally one setpts;
     * with the clip's optical flow or motion blur on, the in-between frames are made at the clip's speed and between the two steps
     * ({@link #motionHead}), so the new frames land on the stretched clip and the shift to its timeline position keeps working.
     */
    private static String speedAndShift(EditingActivity.Clip clip, String speedExpr, int projectFps) {
        String head = motionHead(clip, speedExpr, projectFps);
        if (head.isEmpty()) {
            String curved = curvedSetptsBody(clip, clip.startTime);
            if (curved != null) return "setpts='" + curved + "'";
            return "setpts='(PTS-STARTPTS)/" + speedExpr + "+" + clip.startTime + "/TB'";
        }
        return head + "setpts=PTS+" + clip.startTime + "/TB";
    }

    /**
     * A video clip whose speed has keyframes: the {@code setpts} body that places each source frame where the speed CURVE puts it
     * ({@link VideoSpeedGraph}, the same integral the OpenGL export, the preview and the audio use), plus {@code shiftSeconds}.
     * null for a clip at one constant speed: the caller keeps {@code (PTS-STARTPTS)/speed}.
     */
    private static String curvedSetptsBody(EditingActivity.Clip clip, double shiftSeconds) {
        if (clip.type != EditingActivity.ClipType.VIDEO || clip.keyframes == null || clip.keyframes.keyframes == null
                || !clip.keyframes.isAnimated(EditingActivity.VideoProperties.ValueType.Speed)) return null;
        return VideoSpeedGraph.setptsBody(clip.timeMapSnapshot(), clip.duration, shiftSeconds);
    }

    /**
     * Where a video clip's {@code trim} ends, in SOURCE seconds. A clip's duration is its length on the TIMELINE (it follows the
     * speed), so the source it consumes is read through the speed map, plus a transition's extension. At speed 1 it is the
     * plain {@code start + duration + extension}, exactly as before.
     */
    private static String videoTrimEnd(EditingActivity.Clip clip, double extendMediaDuration) {
        ClipTimeMap map = clip.timeMapSnapshot();
        if (map.isIdentity()) return String.valueOf(clip.startClipTrim + clip.duration + extendMediaDuration);
        return String.format(java.util.Locale.US, "%.6f", clip.startClipTrim + map.sourceOffset(clip.duration + extendMediaDuration));
    }

    /**
     * The first filters of a VIDEO clip that has optical flow and/or motion blur on, each followed by a comma: the speed
     * ({@code setpts}), {@code minterpolate=fps=N} (FFmpeg's motion-compensated interpolation, the counterpart of the OpenGL
     * engine's flow) and {@link #motionBlurFilters}. "" for every other clip. They have to come before scale / rotate /
     * format=yuva420p: minterpolate doesn't take a picture with alpha.
     */
    private static String motionHead(EditingActivity.Clip clip, String speedExpr, int projectFps) {
        if (clip.type != EditingActivity.ClipType.VIDEO) return "";
        boolean flow = clip.hasOpticalFlow();
        String blur = motionBlurFilters(clip, projectFps);
        if (!flow && blur.isEmpty()) return "";
        String curved = curvedSetptsBody(clip, 0);
        StringBuilder sb = new StringBuilder(curved != null ? "setpts='" + curved + "'," : "setpts='(PTS-STARTPTS)/" + speedExpr + "',");
        // minterpolate looks two frames ahead and drops what it holds at the end: without the repeats the clip would stand still for
        // its last two source frames, which is long in slow motion.
        if (flow) sb.append("tpad=stop_mode=clone:stop=2,minterpolate=fps=").append(ClipOpticalFlow.format(clip.opticalFlow.effectiveFps()))
                .append(clip.opticalFlow.ffmpegOptions()).append(',');
        sb.append(blur);
        return sb.toString();
    }

    /**
     * The clip's colour grading as filters, each followed by a comma ("" = none): the colours as a .cube table, the rest with ffmpeg's
     * nearest filters. A picture gets the colours only, because those other filters would lose its transparent parts.
     */
    private static String gradeFilters(EditingActivity.Clip clip) {
        if (clip.type != EditingActivity.ClipType.VIDEO && clip.type != EditingActivity.ClipType.IMAGE) return "";
        ColorGrade.Look look = ColorGrade.look(clip.colorGrade, 0);
        if (look == null) return "";
        StringBuilder out = new StringBuilder();
        boolean video = clip.type == EditingActivity.ClipType.VIDEO;
        if (video && look.fx[0] > 0) out.append(String.format(java.util.Locale.US, "unsharp=5:5:%.3f,", look.fx[0] * 1.5f));
        if (video && look.fx[1] > 0) out.append(String.format(java.util.Locale.US, "unsharp=23:23:%.3f,", look.fx[1] * 0.7f));
        if (look.table != null) {
            try {
                java.io.File dir = new java.io.File(System.getProperty("java.io.tmpdir"), "doubleclips-colour");
                dir.mkdirs();
                java.io.File file = new java.io.File(dir, Integer.toHexString(java.util.Arrays.hashCode(look.table)) + ".cube");
                if (!file.isFile()) {
                    java.io.File part = java.io.File.createTempFile("table", ".part", dir);
                    try (java.io.FileOutputStream to = new java.io.FileOutputStream(part)) {
                        to.write(ColorGrade.cube(look.table).getBytes(java.nio.charset.StandardCharsets.US_ASCII));
                    }
                    if (!part.renameTo(file)) part.delete();
                }
                // inside a filter graph a Windows drive's colon needs escaping, and \ reads as an escape
                out.append("lut3d=file='").append(file.getAbsolutePath().replace('\\', '/').replace(":", "\\:")).append("':interp=trilinear,");
            } catch (java.io.IOException e) {
                e.printStackTrace();   // the clip then keeps its own colours
            }
        }
        if (video && look.fx[3] > 0) out.append(String.format(java.util.Locale.US, "vignette=angle=%.3f,", look.fx[3] * 0.9f));
        if (video && look.fx[2] > 0) out.append("noise=alls=").append(Math.round(look.fx[2] * 35)).append(":allf=t,");
        return out.toString();
    }

    /**
     * An APPROXIMATION of the clip's motion blur for the FFmpeg engine, which has no counterpart of the OpenGL engine's
     * flow-guided streak: the clip is interpolated to {@value #BLUR_SUBFRAMES} times the project frame rate
     * ({@code minterpolate}, motion compensated), the sub-frames inside the exposure are averaged ({@code tmix}) and the result
     * goes back to the project rate. Returns "" (nothing) or filters that each end with a comma.
     *
     * <p>What carries over: Blur (how many of the sub-frames are averaged, read ONCE at the clip's start: no keyframes), Blend
     * (how much weight the newest sub-frame keeps, so the picture stays sharper) and Speed (the blend repeated, up to
     * {@value #BLUR_MAX_REPEATS} times). The streak always trails behind the motion: the Direction setting is not used.
     */
    private static String motionBlurFilters(EditingActivity.Clip clip, int projectFps) {
        if (!clip.hasMotionBlur() || projectFps < 1) return "";
        EditingActivity.VideoProperties.ValueType blurType = EditingActivity.VideoProperties.ValueType.MotionBlur;
        EditingActivity.VideoProperties.ValueType blendType = EditingActivity.VideoProperties.ValueType.MotionBlend;
        float blur = clip.keyframes != null && clip.keyframes.isAnimated(blurType)
                ? clip.keyframes.getValueAtTime(clip, clip.startTime, blurType) : clip.videoProperties.getValue(blurType);
        float blend = clip.keyframes != null && clip.keyframes.isAnimated(blendType)
                ? clip.keyframes.getValueAtTime(clip, clip.startTime, blendType) : clip.videoProperties.getValue(blendType);
        float length = Math.max(0f, Math.min(1f, blur / ClipMotionBlur.SCALE_MAX));
        float keep = Math.max(0f, Math.min(1f, blend / ClipMotionBlur.SCALE_MAX));
        int frames = Math.round(length * BLUR_SUBFRAMES);
        if (length <= 0f || frames < 2) return ""; // Blur 0, or so little of the frame that there is nothing to average
        StringBuilder weights = new StringBuilder();
        for (int i = 0; i < frames; i++) {
            double w = (1.0 - keep) / frames + (i == frames - 1 ? keep : 0.0); // the newest sub-frame keeps the Blend
            if (i > 0) weights.append(' ');
            weights.append(String.format(java.util.Locale.ROOT, "%.4f", w));
        }
        int repeats = Math.min(BLUR_MAX_REPEATS, clip.motionBlur.effectivePasses());
        StringBuilder sb = new StringBuilder();
        sb.append("minterpolate=fps=").append(projectFps * BLUR_SUBFRAMES).append(":mi_mode=mci,");
        for (int r = 0; r < repeats; r++) {
            sb.append("tmix=frames=").append(frames).append(":weights='").append(weights).append("',");
        }
        sb.append("fps=").append(projectFps).append(",");
        return sb.toString();
    }

    public static List<String> getUnsupportedAnimationFeatures(Context context, EditingActivity.Timeline timeline) {
        java.util.LinkedHashSet<String> found = new java.util.LinkedHashSet<>();
        if (timeline == null || timeline.tracks == null) return new ArrayList<>(found);
        ClipAnimationAssets.loadAll(context);
        for (EditingActivity.Track track : timeline.tracks) {
            if (track == null || track.clips == null) continue;
            for (EditingActivity.Clip clip : track.clips) {
                if (clip == null) continue;
                if (clip.hasMasks() && clip.type != EditingActivity.ClipType.AUDIO) {
                    // A per-frame animated mask doesn't fit a filter graph: the OpenGL engine draws it, this one ignores it.
                    found.add(I18n.t("Clip masks (OpenGL only: FFmpeg draws the clip without its mask)"));
                }
                if (clip.hasChromaKeys() && (clip.type == EditingActivity.ClipType.VIDEO || clip.type == EditingActivity.ClipType.IMAGE)) {
                    // The keying (shadow, feather and clean up edge included) is drawn by the OpenGL shader only.
                    found.add(I18n.t(clip.chromaKeys.size() > 1 ? "The chroma keys are skipped (OpenGL only: FFmpeg draws the clip with its background colour)" : "The chroma key is skipped (OpenGL only: FFmpeg draws the clip with its background colour)"));
                }
                if (clip.type == EditingActivity.ClipType.VIDEO && clip.hasOpticalFlow() && !clip.opticalFlow.blends()) {
                    // FFmpeg's own motion-compensated interpolation: right in kind, but a software filter on a phone's CPU.
                    found.add(I18n.t(clip.opticalFlow.method() == ClipOpticalFlow.Method.GLITCH ? "The glitch morph is made by FFmpeg's minterpolate here: it looks different from the preview and is very slow on a phone (the OpenGL engine uses the GPU, and is the one the preview shows)" : "Optical flow is made by FFmpeg's minterpolate here: it looks different from the preview and is very slow on a phone (the OpenGL engine uses the GPU, and is the one the preview shows)"));
                }
                if (clip.type == EditingActivity.ClipType.VIDEO && clip.hasMotionBlur()) {
                    // The OpenGL engine streaks along the optical flow; FFmpeg can only blend interpolated sub-frames.
                    found.add(I18n.f("Motion blur is approximated (minterpolate + frame blending, trailing only, Blur / Blend read at the clip's start, up to %s repeats; the OpenGL engine draws the real one, and this is slow)", BLUR_MAX_REPEATS));
                }
                if (clip.isEndTransitionEnabled() && clip.endTransition != null && clip.endTransition.effect != null) {
                    TransitionStyle dataDriven = TransitionStyleLoader.get(clip.endTransition.effect.style);
                    // (An id xfade also has keeps using xfade, see FXCommandEmitter: nothing to warn about.)
                    if (dataDriven != null && !FXCommandEmitter.FXRegistry.transitionFXMap.containsKey(
                            FXCommandEmitter.FXRegistry.normalizeId(clip.endTransition.effect.style))) {
                        found.add(I18n.f("The '%s' transition style (OpenGL only: FFmpeg just cuts from one clip to the next)", dataDriven.getName()));
                    }
                }
                if (clip.clipEffect != null && clip.clipEffect.style != null && clip.type != EditingActivity.ClipType.EFFECT) {
                    EffectStyle own = EffectStyleLoader.get(clip.clipEffect.style);
                    found.add(I18n.f("The '%s' clip effect (OpenGL only: FFmpeg draws the clip without it)", own != null ? own.getName() : clip.clipEffect.style));
                }
                if (clip.colorGrade != null && clip.colorGrade.enabled && clip.type != EditingActivity.ClipType.AUDIO) {
                    if (clip.colorGrade.mask != null) found.add(I18n.t("Color grading masks (OpenGL only: FFmpeg grades the whole picture)"));
                    if (clip.colorGrade.isKeyed()) found.add(I18n.t("Color grading keyframes (OpenGL only: FFmpeg uses the clip's first values)"));
                }
                if (VelocityEffect.known(clip.velocityEffect) && clip.type == EditingActivity.ClipType.VIDEO) {
                    found.add(I18n.t("Velocity effects (OpenGL only: FFmpeg draws the clip without them)"));
                }
                if (clip.type == EditingActivity.ClipType.EFFECT && clip.effect != null && clip.effect.style != null) {
                    // An effect clip filters the whole picture drawn so far (an adjustment layer); a filter graph per clip can't do that.
                    EffectStyle effectStyle = EffectStyleLoader.get(clip.effect.style);
                    if (effectStyle != null) {
                        found.add(I18n.f("The '%s' effect (OpenGL only: FFmpeg can't filter the layers below an effect clip, so the clip is skipped)", effectStyle.getName()));
                    }
                    continue;
                }
                if (clip.type == EditingActivity.ClipType.TEXT) {
                    collectUnsupportedTextStyle(clip, found);
                    collectTextAnimations(clip, found);
                    // drawtext can't animate at all: text in / out animations (and per-character ones) are OpenGL-only.
                    if (clip.textStyle != null && clip.textStyle.animatesPerUnit() && hasAnimation(clip)) {
                        found.add(I18n.f("Text animated per %s (%s)", I18n.t(clip.textStyle.unitMode.toLowerCase()), clip.textStyle.name == null ? I18n.t("custom") : clip.textStyle.name));
                    } else if (hasAnimation(clip)) {
                        found.add(I18n.t("In / out animations on text clips"));
                    }
                    continue;
                }
                collectUnsupportedAnimation(clip.inAnimation, ClipAnimation.Direction.IN, found);
                collectUnsupportedAnimation(clip.outAnimation, ClipAnimation.Direction.OUT, found);
            }
        }
        return new ArrayList<>(found);
    }

    /** What of a text clip's look drawtext can't do: it only has the font's own faces, and left-aligned lines. */
    private static void collectUnsupportedTextStyle(EditingActivity.Clip clip, java.util.Set<String> found) {
        TextStyle style = textStyleOf(clip);
        if (style.italic) found.add(I18n.t("Italic text"));
        if (style.letterSpacing != 0f) found.add(I18n.t("Letter spacing in text"));
        if (style.lineSpacing != 0f) found.add(I18n.t("Line spacing in text"));
        if (style.hasShadow()) found.add(I18n.t("Text shadow"));
        if (style.hasBackgroundBox()) found.add(I18n.t("Text background box"));
        if (style.wrapWidth > 0.01f) found.add(I18n.t("Text wrap width"));
        if (style.bold && TextRasterizer.resolveFont(style) != null) found.add(I18n.t("Bold text in an imported or system font (only the default font has a bold face)"));
        if (!TextStyle.ALIGN_LEFT.equals(style.alignmentOrDefault()) && clip.textContent != null && clip.textContent.contains("\n")) {
            found.add(I18n.t("Centre / right aligned text on several lines"));
        }
    }

    /** A text clip's own In / Out / Loop animations: drawtext can't play any of them. */
    private static void collectTextAnimations(EditingActivity.Clip clip, java.util.Set<String> found) {
        for (EditingActivity.AnimationClip slot : new EditingActivity.AnimationClip[]{clip.textInAnimation, clip.textOutAnimation, clip.textLoopAnimation}) {
            if (slot == null || SharedPackage.textAnimation(slot.type) == null) continue;
            found.add(I18n.t("Text animations are skipped (only the OpenGL export draws them)"));
        }
    }

    private static boolean hasAnimation(EditingActivity.Clip clip) {
        return (clip.inAnimation != null && clip.inAnimation.type != null && !clip.inAnimation.type.isEmpty() && !"none".equals(clip.inAnimation.type))
                || (clip.outAnimation != null && clip.outAnimation.type != null && !clip.outAnimation.type.isEmpty() && !"none".equals(clip.outAnimation.type));
    }

    private static void collectUnsupportedAnimation(EditingActivity.AnimationClip slot, ClipAnimation.Direction wanted,
                                                    java.util.Set<String> found) {
        if (slot == null || slot.type == null || slot.type.isEmpty() || "none".equals(slot.type)) return;
        ClipAnimation def = ClipAnimationLoader.get(slot.type);
        if (def == null) {
            found.add(I18n.f("The %s animation '%s' is not installed", wanted.json, slot.type));
        } else if (def.getDirection() != wanted) {
            found.add(I18n.f("'%s' is an %s animation and can't be used as an %s animation", slot.type, def.getDirection().json, wanted.json));
        } else {
            for (ClipAnimation.Channel ch : ClipAnimationFFmpeg.unsupportedChannels(def)) {
                found.add(I18n.f("'%s' animates %s, which FFmpeg can't do", def.getName(), ch.json));
            }
        }
    }

    public static String generateCmdFull(Context context, EditingActivity.VideoSettings settings, EditingActivity.Timeline timeline, MainAreaScreen.ProjectData data, boolean isTemplateCommand, boolean isTrimAllowed) {

        RenderSettings renderSettings = new RenderSettings(settings, timeline, new EditingActivity.Clip[0], data, 0, false, isTemplateCommand, isTrimAllowed);
        return generateCmdFull(context, renderSettings);
    }
    public static String generateCmdFull(Context context, RenderSettings renderSettings) {
        int clipCount = renderSettings.timeline.getAllClipCount();

        StringBuilder cmd = new StringBuilder();
        int renderingIndex = 0;
        if(renderSettings.settings.getClipCap() <= 0) return "Invalid argument: Clip Cap should be greater than 0";
        while (clipCount > 0)
        {
            if(clipCount > renderSettings.settings.getClipCap())
            {
                renderSettings.renderingIndex = renderingIndex;
                renderSettings.isFinal = false;
                cmd.append(generateExportCmdPartially(context, renderSettings, renderSettings.settings.getClipCap(), renderingIndex * renderSettings.settings.getClipCap()))
                        .append(Constants.DEFAULT_MULTI_FFMPEG_COMMAND_REGEX);

                clipCount -= renderSettings.settings.getClipCap();
            }
            else {
                renderSettings.renderingIndex = renderingIndex;
                renderSettings.isFinal = true;
                cmd.append(generateExportCmdPartially(context, renderSettings, clipCount, renderingIndex * renderSettings.settings.getClipCap()));
                break;
            }
            renderingIndex++;
        }
        return cmd.toString();
    }


    /**
     *
     * Get the Expr for keyframe rendering.
     * @param keyframes Total keyframe of the Clip
     * @param startIndex Index for prevKeyframe. Put 0 for start.
     * @param valueType (scaleX, scaleY, posX, posY, Rot)
     * @return Expression for FFmpeg in String format.
     *
     */
    /**
     * The ffmpeg expression of one property over time. Only the keyframes that hold the property take part (an
     * old-style keyframe holds all of them, see {@link KeyframeChannels}); when none does it is just the clip's static
     * value. {@code startIndex} counts within those keyframes (every caller passes 0).
     */
    public static String getKeyframeFFmpegExpr(List<EditingActivity.Keyframe> keyframes, EditingActivity.Clip clip, int startIndex, EditingActivity.VideoProperties.ValueType valueType)
    {
        List<EditingActivity.Keyframe> holders = new ArrayList<>(keyframes.size());
        for (EditingActivity.Keyframe k : keyframes) {
            if (k.animates(valueType)) holders.add(k);
        }
        if (holders.isEmpty()) return String.valueOf(clip.videoProperties.getValue(valueType));
        if (startIndex == 0 && holders.size() > MAX_CHAINED_KEYS) return searchedKeyframeExpr(holders, clip, valueType, 0, holders.size() - 1);
        return getKeyframeFFmpegExprOf(holders, clip, startIndex, valueType);
    }

    /** FFmpeg refuses an expression nested about 100 deep, and one if() per keyframe inside the last nests that deep (motion tracking). */
    private static final int MAX_CHAINED_KEYS = 40;

    /** Many keyframes: the segment is searched by halves, so the nesting only grows with the logarithm of their number. */
    private static String searchedKeyframeExpr(List<EditingActivity.Keyframe> keys, EditingActivity.Clip clip, EditingActivity.VideoProperties.ValueType valueType, int lo, int hi)
    {
        String timeUnit = valueType == EditingActivity.VideoProperties.ValueType.Speed || valueType == EditingActivity.VideoProperties.ValueType.Opacity ? "T" : "t";
        EditingActivity.Keyframe prev = keys.get(lo), next = keys.get(hi);
        if (hi - lo == 1) {
            String segment = prev.value.getValue(valueType) == next.value.getValue(valueType) ? String.valueOf(prev.value.getValue(valueType))
                    : generateEasing(prev, next, clip, valueType, timeUnit);
            if (prev.easing != EditingActivity.EasingType.NONE || hi != keys.size() - 1) return segment;
            // "hold" never reaches the next value by itself: from the last keyframe on it is that one's
            return getIfExpr(getConditionTwo(timeUnit, "<", String.valueOf(getTimeInTimebase(timeUnit, valueType, next, clip))), segment, String.valueOf(next.value.getValue(valueType)));
        }
        int mid = (lo + hi) >>> 1;
        return getIfExpr(getConditionTwo(timeUnit, "<", String.valueOf(getTimeInTimebase(timeUnit, valueType, keys.get(mid), clip))),
                searchedKeyframeExpr(keys, clip, valueType, lo, mid), searchedKeyframeExpr(keys, clip, valueType, mid, hi));
    }

    /** {@link #getKeyframeFFmpegExpr} over keyframes that all hold {@code valueType}. */
    private static String getKeyframeFFmpegExprOf(List<EditingActivity.Keyframe> keyframes, EditingActivity.Clip clip, int startIndex, EditingActivity.VideoProperties.ValueType valueType)
    {
        StringBuilder keyframeExprString = new StringBuilder();

        // TODO: Add a 1.0 or fallback clip.videoProperties (reset properties) keyframe right after the clip duration, as it will filter out the keyframe 'else' ffmpeg.
        if(startIndex + 1 >= keyframes.size()) return String.valueOf(keyframes.get(startIndex).value.getValue(valueType)); // Default value (prevKeyframe)
//        if(startIndex + 1 >= keyframes.size()) return String.valueOf(clip.videoProperties.getValue(valueType)); // Default value

        EditingActivity.Keyframe prevKeyframe = keyframes.get(startIndex);

        // Find the furthest keyframe with the same value to optimize the expression by merging segments
        int nextIndex = startIndex + 1;
        while (nextIndex + 1 < keyframes.size() &&
                keyframes.get(nextIndex).value.getValue(valueType) == prevKeyframe.value.getValue(valueType)) {
            nextIndex++;
        }
        EditingActivity.Keyframe nextKeyframe = keyframes.get(nextIndex);

        // Input time for zoompan expression, time for other.
//        String timeUnit =
//                (valueType == EditingActivity.VideoProperties.ValueType.ScaleX || valueType == EditingActivity.VideoProperties.ValueType.ScaleY) ?
//                        "it" :
//                        valueType == EditingActivity.VideoProperties.ValueType.Speed || valueType == EditingActivity.VideoProperties.ValueType.Opacity ?
//                                "T" : "t";
        // TODO: If zooming feature is up, then use "it" for it. Scale isn't it based.
        String timeUnit = "t"; // default
        if (valueType == EditingActivity.VideoProperties.ValueType.Speed || valueType == EditingActivity.VideoProperties.ValueType.Opacity) {
            timeUnit = "T";
        } else if (valueType == EditingActivity.VideoProperties.ValueType.ScaleX || valueType == EditingActivity.VideoProperties.ValueType.ScaleY) {
            // For now scale is handled by 'scale' filter which uses 't',
            // but we might want 'it' if zoompan is enabled.
            // For now, let's stick to 't' for the scale filter.
            timeUnit = "t";
        }

        // Skipping matching value element
        // Only return a constant value if we've reached the end of the keyframes with this value.
        // If there are more keyframes with different values, we must continue the recursion.
        if(prevKeyframe.value.getValue(valueType) == nextKeyframe.value.getValue(valueType) && nextIndex + 1 >= keyframes.size())
            return String.valueOf(prevKeyframe.value.getValue(valueType));

        keyframeExprString
                .append("if(")
//                .append("gte(").append(timeUnit).append(",").append(prevKeyframe.getLocalTime()).append(")")
//                .append("*")
//                .append("lte(").append(timeUnit).append(",").append(nextKeyframe.getLocalTime()).append(")").append(",")

                .append(getConditionThree(
                        timeUnit,
                        String.valueOf(getTimeInTimebase(timeUnit, valueType, prevKeyframe, clip)),
                        String.valueOf(getTimeInTimebase(timeUnit, valueType, nextKeyframe, clip)), "~")
                ).append(",")
                // insert the expr here
                // previous: nextKeyframe.value.getValue(valueType)
                .append(generateEasing(prevKeyframe, nextKeyframe, clip, valueType, timeUnit)).append(",")
                .append(getKeyframeFFmpegExprOf(keyframes, clip, startIndex + 1, valueType))
                .append(")");

        return keyframeExprString.toString();
    }

    public static String generateEasing(EditingActivity.Keyframe prevKey, EditingActivity.Keyframe nextKey, EditingActivity.Clip clip, EditingActivity.VideoProperties.ValueType type, String timeUnit)
    {
        // Get global time for Speed as it use T as Timebase, global Time.
        return generateEasing(prevKey.value.getValue(type),
                nextKey.value.getValue(type),
                getTimeInTimebase(timeUnit, type, prevKey, clip),
                (nextKey.getLocalTime() - prevKey.getLocalTime()),
                prevKey.easing,
                timeUnit);
    }

    public static String generateEasing(float prevValue, float nextValue, float offset, float duration, EditingActivity.EasingType type, String timeUnit) {
        StringBuilder expr = new StringBuilder();
        String r = getClipRatio(offset, duration, timeUnit); // clip((t-offset)/duration,0,1)

        String start = Float.toString(prevValue);
        String end = Float.toString(nextValue);
        String delta = "(" + end + "-" + start + ")";

        switch (type) {
            // TODO: Add visualizer for these type like CapCut

            // None
            case NONE:
                return expr.append(start).toString();

            // Linear
            case LINEAR:
                return expr.append(start).append("+").append(delta).append("*").append(r).toString();

            // Sine
            case EASE_IN_SINE:
                return expr.append(start).append("+").append(delta).append("*").append("(1-cos(").append(r).append("*PI/2))").toString();
            case EASE_OUT_SINE:
                return expr.append(start).append("+").append(delta).append("*").append("sin(").append(r).append("*PI/2)").toString();
            case EASE_IN_OUT_SINE:
                return expr.append(start).append("+").append(delta).append("*").append("((1-cos(PI*").append(r).append("))/2)").toString();

            // Quadratic
            case EASE_IN_QUAD:
                return expr.append(start).append("+").append(delta).append("*").append("pow(").append(r).append(",2)").toString();
            case EASE_OUT_QUAD:
                return expr.append(start).append("+").append(delta).append("*").append("(1-pow(1-").append(r).append(",2))").toString();
            case EASE_IN_OUT_QUAD:
                return expr.append(start).append("+").append(delta).append("*")
                        .append("(")
                        //.append(r).append("<0.5? 2*pow(").append(r).append(",2) :1-pow(-2*").append(r).append("+2,2)/2")
                        .append(getIfExpr(getConditionTwo(r, "<", "0.5"),"2*pow(" + r + ",2)","1-pow(-2*" + r + "+2,2)/2"))
                        .append(")")
                        .toString();

            // Cubic
            case EASE_IN_CUBIC:
                return expr.append(start).append("+").append(delta).append("*").append("pow(").append(r).append(",3)").toString();
            case EASE_OUT_CUBIC:
                return expr.append(start).append("+").append(delta).append("*").append("(1-pow(1-").append(r).append(",3))").toString();
            case EASE_IN_OUT_CUBIC:
                return expr.append(start).append("+").append(delta).append("*")
                        .append("(")
                        //.append(r).append("<0.5?4*pow(").append(r).append(",3):1-pow(-2*").append(r).append("+2,3)/2")
                        .append(getIfExpr(getConditionTwo(r, "<", "0.5"),"4*pow(" + r + ",3)","1-pow(-2*" + r + "+2,3)/2"))
                        .append(")")
                        .toString();

            // Quartic
            case EASE_IN_QUART:
                return expr.append(start).append("+").append(delta).append("*").append("pow(").append(r).append(",4)").toString();
            case EASE_OUT_QUART:
                return expr.append(start).append("+").append(delta).append("*").append("(1-pow(1-").append(r).append(",4))").toString();
            case EASE_IN_OUT_QUART:
                return expr.append(start).append("+").append(delta).append("*")
                        .append("(")
                        //.append(r).append("<0.5?8*pow(").append(r).append(",4):1-pow(-2*").append(r).append("+2,4)/2")
                        .append(getIfExpr(getConditionTwo(r, "<", "0.5"),"8*pow(" + r + ",4)","1-pow(-2*" + r + "+2,4)/2"))
                        .append(")")
                        .toString();

            // Quintic
            case EASE_IN_QUINT:
                return expr.append(start).append("+").append(delta).append("*").append("pow(").append(r).append(",5)").toString();
            case EASE_OUT_QUINT:
                return expr.append(start).append("+").append(delta).append("*").append("(1-pow(1-").append(r).append(",5))").toString();
            case EASE_IN_OUT_QUINT:
                return expr.append(start).append("+").append(delta).append("*")
                        .append("(")
                        //.append(r).append("<0.5?16*pow(").append(r).append(",5):1-pow(-2*").append(r).append("+2,5)/2")
                        .append(getIfExpr(getConditionTwo(r, "<", "0.5"),"16*pow(" + r + ",5)","1-pow(-2*" + r + "+2,5)/2"))
                        .append(")")
                        .toString();

            // Exponential
            case EASE_IN_EXPO:
                // normalized so r=0 -> 0, r=1 -> 1
                return expr.append(start).append("+").append(delta).append("*")
                        .append("((pow(2,10*").append(r).append(")-1)/1023)").toString();
            case EASE_OUT_EXPO:
                return expr.append(start).append("+").append(delta).append("*")
                        .append("(1-pow(2,-10*").append(r).append("))").toString();
            case EASE_IN_OUT_EXPO:
                return expr.append(start).append("+").append(delta).append("*")
                        .append("(")
//                        .append(r).append("==0?0:").append(r).append("==1?1:")
//                        .append("(").append(r).append("<0.5?pow(2,20*").append(r).append("-10)/2:(2-pow(2,-20*").append(r).append("+10))/2").append(")")
                        .append(
                                getIfExpr(
                                        getConditionTwo(r, "==", "0"),
                                        "0",
                                        getIfExpr(
                                                getConditionTwo(r, "==", "1"),
                                                "1",
                                                getIfExpr(
                                                        getConditionTwo(r, "<", "0.5"),
                                                        "pow(2,20*" + r + "-10)/2",
                                                        "(2-pow(2,-20*" + r + "+10))/2"
                                                )
                                                )
                                )
                        )
                        .append(")")
                        .toString();

            // Circular
            case EASE_IN_CIRC:
                return expr.append(start).append("+").append(delta).append("*")
                        .append("(1-sqrt(1-").append(r).append("*").append(r).append("))").toString();
            case EASE_OUT_CIRC:
                return expr.append(start).append("+").append(delta).append("*")
                        .append("sqrt(1-pow(").append(r).append("-1,2))").toString();
            case EASE_IN_OUT_CIRC:
                return expr.append(start).append("+").append(delta).append("*")
                        //.append("(").append(r).append("<0.5?(1-sqrt(1-pow(2*").append(r).append(",2)))/2:(sqrt(1-pow(-2*").append(r).append("+2,2))+1)/2").append(")")
                        .append(getIfExpr(getConditionTwo(r, "<", "0.5"),"(1-sqrt(1-pow(2*" + r + ",2)))/2","(sqrt(1-pow(-2*" + r + "+2,2))+1)/2"))
                        .toString();

            // Back
            case EASE_IN_BACK:
                // c1 = 1.70158, c3 = c1 + 1 = 2.70158
                return expr.append(start).append("+").append(delta).append("*")
                        .append("(2.70158*pow(").append(r).append(",3)-1.70158*pow(").append(r).append(",2))")
                        .toString();
            case EASE_OUT_BACK:
                return expr.append(start).append("+").append(delta).append("*")
                        .append("(1+2.70158*pow(").append(r).append("-1,3)+1.70158*pow(").append(r).append("-1,2))")
                        .toString();
            case EASE_IN_OUT_BACK:
                // c1=1.70158, c2=c1*1.525=2.5949099999999997
                return expr.append(start).append("+").append(delta).append("*")
                        .append("(")
//                        .append(r).append("<0.5? (pow(2*").append(r).append(",2)*(((2.5949099999999997)+1)*2*").append(r).append("-2.5949099999999997))/2")
//                        .append(": (pow(2*").append(r).append("-2,2)*(((2.5949099999999997)+1)*(2*").append(r).append("-2)+2.5949099999999997)+2)/2")
                        .append(getIfExpr(getConditionTwo(r, "<", "0.5"),
                                "(pow(2*" + r + ",2)*(((2.5949099999999997)+1)*2*" + r + "-2.5949099999999997))/2",
                                "(pow(2*" + r + "-2,2)*(((2.5949099999999997)+1)*(2*" + r + "-2)+2.5949099999999997)+2)/2"))
                        .append(")")
                        .toString();

            // Elastic
            case EASE_IN_ELASTIC:
                return expr.append(start).append("+").append(delta).append("*")
                        .append("(")
//                        .append(r).append("==0?0:").append(r).append("==1?1:-pow(2,10*").append(r).append("-10)*sin((").append(r).append("*10-10.75)*(2*PI/3))")
                        .append(getIfExpr(getConditionTwo(r, "==", "0"),"0",
                                getIfExpr(getConditionTwo(r, "==", "1"),"1",
                                        "-pow(2,10*" + r + "-10)*sin((" + r + "*10-10.75)*(2*PI/3))"
                                )))
                        .append(")")
                        .toString();
            case EASE_OUT_ELASTIC:
                return expr.append(start).append("+").append(delta).append("*")
                        .append("(")
//                        .append(r).append("==0?0:").append(r).append("==1?1:pow(2,-10*").append(r).append(")*sin((").append(r).append("*10-0.75)*(2*PI/3))+1")
                        .append(getIfExpr(getConditionTwo(r, "==", "0"),"0",
                                getIfExpr(getConditionTwo(r, "==", "1"),"1",
                                        "pow(2,-10*" + r + ")*sin((" + r + "*10-0.75)*(2*PI/3))+1"
                                )))
                        .append(")")
                        .toString();
            case EASE_IN_OUT_ELASTIC:
                return expr.append(start).append("+").append(delta).append("*")
                        .append("(")
//                        .append(r).append("==0?0:").append(r).append("==1?1:")
//                        .append("(").append(r).append("<0.5?-(pow(2,20*").append(r).append("-10)*sin((20*").append(r).append("-11.125)*(2*PI/4.5)))/2:(pow(2,-20*").append(r).append("+10)*sin((20*").append(r).append("-11.125)*(2*PI/4.5)))/2+1").append(")")
                        .append(getIfExpr(getConditionTwo(r, "==", "0"),"0",
                                getIfExpr(getConditionTwo(r, "==", "1"),"1",
                                getIfExpr(getConditionTwo(r, "<", "0.5"),"-(pow(2,20*" + r + "-10)*sin((20*" + r + "-11.125)*(2*PI/4.5)))/2", "(pow(2,-20*" + r + "+10)*sin((20*" + r + "-11.125)*(2*PI/4.5)))/2+1"
                                ))))
                        .append(")")
                        .toString();


            // TODO: Bounce easing error. Code too long to fix.
            // Bounce (using piecewise bounceOut)
            case EASE_OUT_BOUNCE: {
                // bounceOut piecewise
//                String bo =
//                        "(" + r + "<" + (1f/2.75f) + "?" +
//                                (7.5625f) + "*" + r + "*" + r +
//                                ":" + r + "<" + (2f/2.75f) + "?" +
//                                (7.5625f) + "*pow(" + r + "-" + (1.5f/2.75f) + ",2)+" + 0.75f +
//                                ":" + r + "<" + (2.5f/2.75f) + "?" +
//                                (7.5625f) + "*pow(" + r + "-" + (2.25f/2.75f) + ",2)+" + 0.9375f +
//                                ":" +
//                                (7.5625f) + "*pow(" + r + "-" + (2.625f/2.75f) + ",2)+" + 0.984375f +
//                                ")";
                String bo = getIfExpr(getConditionTwo(r, "<", Float.toString(1f/2.75f)),
                        (7.5625f) + "*" + r + "*" + r,
                        getIfExpr(getConditionTwo(r, "<", Float.toString(2f/2.75f)),
                        (7.5625f) + "*pow(" + r + "-" + (1.5f/2.75f) + ",2)+" + 0.75f,
                        getIfExpr(getConditionTwo(r, "<", Float.toString(2.5f/2.75f)),
                                (7.5625f) + "*pow(" + r + "-" + (2.25f/2.75f) + ",2)+" + 0.9375f,
                                (7.5625f) + "*pow(" + r + "-" + (2.625f/2.75f) + ",2)+" + 0.984375f
                                )));
                return expr.append(start).append("+").append(delta).append("*").append(bo).toString();
            }
            case EASE_IN_BOUNCE:
                // 1 - bounceOut(1 - r)
                return expr.append(start).append("+").append(delta).append("*")
//                        .append("(1-(")
//                        .append("(").append("(").append("1-").append(r).append(")<").append(1f/2.75f).append("?")
//                        .append(7.5625f).append("*pow(1-").append(r).append(",2):")
//                        .append("(").append("1-").append(r).append(")<").append(2f/2.75f).append("?")
//                        .append(7.5625f).append("*pow(1-").append(r).append("-").append(1.5f/2.75f).append(",2)+0.75:")
//                        .append("(").append("1-").append(r).append(")<").append(2.5f/2.75f).append("?")
//                        .append(7.5625f).append("*pow(1-").append(r).append("-").append(2.25f/2.75f).append(",2)+0.9375:").
//                        .append(7.5625f).append("*pow(1-").append(r).append("-").append(2.625f/2.75f).append(",2)+0.984375")
//                        .append(")")
//                        .append("))")

                        .append(getIfExpr(getConditionTwo("(1-(((1-" + r + ")", "<", Float.toString(1f/2.75f)),
                                7.5625f + "*pow(1-" + r + ",2)",
                                getIfExpr(getConditionTwo("(1-" + r + ")", "<", Float.toString(2f/2.75f)),
                                        7.5625f + "*pow(1-" + r + "-" + (1.5f/2.75f) + ",2)+0.75",
                                getIfExpr(getConditionTwo("(1-" + r + ")", "<", Float.toString(2.5f/2.75f)),
                                        7.5625f + "*pow(1-" + r + "-" + (2.25f/2.75f) + ",2)+0.9375",
                                        7.5625f + "*pow(1-" + r + "-" + (2.625f/2.75f) + ",2)+0.984375"
                                        )
                                )
                        ))
                        .toString();
            case EASE_IN_OUT_BOUNCE:
                String bo = getIfExpr(getConditionTwo(r, "<", Float.toString(1f/2.75f)),
                        (7.5625f) + "*" + r + "*" + r,
                        getIfExpr(getConditionTwo(r, "<", Float.toString(2f/2.75f)),
                                (7.5625f) + "*pow(" + r + "-" + (1.5f/2.75f) + ",2)+" + 0.75f,
                                getIfExpr(getConditionTwo(r, "<", Float.toString(2.5f/2.75f)),
                                        (7.5625f) + "*pow(" + r + "-" + (2.25f/2.75f) + ",2)+" + 0.9375f,
                                        (7.5625f) + "*pow(" + r + "-" + (2.625f/2.75f) + ",2)+" + 0.984375f
                                )));
                String bi = getIfExpr(getConditionTwo("(1-(((1-" + r + ")", "<", Float.toString(1f/2.75f)),
                        7.5625f + "*pow(1-" + r + ",2)",
                        getIfExpr(getConditionTwo("(1-" + r + ")", "<", Float.toString(2f/2.75f)),
                                7.5625f + "*pow(1-" + r + "-" + (1.5f/2.75f) + ",2)+0.75",
                                getIfExpr(getConditionTwo("(1-" + r + ")", "<", Float.toString(2.5f/2.75f)),
                                        7.5625f + "*pow(1-" + r + "-" + (2.25f/2.75f) + ",2)+0.9375",
                                        7.5625f + "*pow(1-" + r + "-" + (2.625f/2.75f) + ",2)+0.984375"
                                )
                        )
                );


                return expr.append(start).append("+").append(delta).append("*")
                        .append("(").append(r).append("<0.5?(1-(")
                        .append("(").append("1-2*").append(r).append(")<").append(1f/2.75f).append("?")
                        .append(7.5625f).append("*pow(1-2*").append(r).append(",2):")
                        .append("(").append("1-2*").append(r).append(")<").append(2f/2.75f).append("?")
                        .append(7.5625f).append("*pow(1-2*").append(r).append("-").append(1.5f/2.75f).append(",2)+0.75:")
                        .append("(").append("1-2*").append(r).append(")<").append(2.5f/2.75f).append("?")
                        .append(7.5625f).append("*pow(1-2*").append(r).append("-").append(2.25f/2.75f).append(",2)+0.9375:")
                        .append(7.5625f).append("*pow(1-2*").append(r).append("-").append(2.625f/2.75f).append(",2)+0.984375")
                        .append(")")
                        .append("))/2:(1+(")
                        .append("(").append("2*").append(r).append("-1)<").append(1f/2.75f).append("?")
                        .append(7.5625f).append("*pow(2*").append(r).append("-1,2):")
                        .append("(").append("2*").append(r).append("-1)<").append(2f/2.75f).append("?")
                        .append(7.5625f).append("*pow(2*").append(r).append("-1-").append(1.5f/2.75f).append(",2)+0.75:")
                        .append("(").append("2*").append(r).append("-1)<").append(2.5f/2.75f).append("?")
                        .append(7.5625f).append("*pow(2*").append(r).append("-1-").append(2.25f/2.75f).append(",2)+0.9375:")
                        .append(7.5625f).append("*pow(2*").append(r).append("-1-").append(2.625f/2.75f).append(",2)+0.984375")
                        .append(")")
                        .append("))/2)")

                        .append(getIfExpr(getConditionTwo(r, "<", "0.5"), bi, bo))
                        .toString();

            default:
                return expr.append(start).append("+").append(delta).append("*").append(r).toString();
        }
    }

    public static String getClipRatio(float offset, float duration, String timeUnit)
    {
        return "clip((" + timeUnit + "-" + offset + ")/" + duration + ",0,1)";
    }
    public static String getIfExpr(String condition, String thenExpr, String elseExpr)
    {
        return "if(" + condition + "," + thenExpr + "," + elseExpr +")";
    }
    public static String getConditionTwo(String a, String operator, String b)
    {
        switch (operator) {
            case "<":
                return "lt(" + a + "," + b + ")";
            case "<=":
                return "lte(" + a + "," + b + ")";
            case ">":
                return "gt(" + a + "," + b + ")";
            case ">=":
                return "gte(" + a + "," + b + ")";
            case "==":
                return "eq(" + a + "," + b + ")";
            case "!=":
                return "neq(" + a + "," + b + ")";
            case "&&":
                return "and(" + a + "," + b + ")";
            case "||":
                return "or(" + a + "," + b + ")";
            default:
                return "";
        }
    }
    public static String getConditionThree(String a, String b, String c, String operator)
    {
        switch (operator)
        {
            case "~":
                return "between(" + a + "," + b + "," + c +")";
            case "[~)":
                return "(gte(" + a + ", " + b + ") * lt(" + a + ", " + c + "))";
            case "---":
                return "---";
            default:
                return "";
        }
    }


    public static float getTimeInTimebase(String timebase, EditingActivity.VideoProperties.ValueType type, EditingActivity.Keyframe keyframe, EditingActivity.Clip clip)
    {
        if (Objects.equals(timebase, "T")) {
            if (type == EditingActivity.VideoProperties.ValueType.Speed) {
                // Speed is used in setpts (before project startTime shift).
                // Input T starts at clip.startClipTrim.
                return keyframe.getLocalTime() + clip.startClipTrim;
            }
            // Opacity is used in geq (after project startTime shift).
            // T reflects the global timestamp.
            return keyframe.getGlobalTime(clip);
        }

        if (Objects.equals(timebase, "t")) {
            // scale, rotate, hue etc. are applied after setpts shift.
            // t reflects the global timestamp.
            return keyframe.getGlobalTime(clip);
        }

        if (Objects.equals(timebase, "n")) {
            // scale, rotate, hue etc. are applied at the start of the first frame.
            // n reflects the local frame count.
            return keyframe.getLocalFrame();
        }

        if (Objects.equals(timebase, "it")) {
            // it is input time (usually for zoompan), starts at 0 for the filter input.
            return keyframe.getLocalTime();
        }

        return keyframe.getLocalTime();
    }









    public static class FfmpegFilterComplexTags {
        public static class MapUsableTag implements BaseMapTag<EditingActivity.Clip, String> {
            public EditingActivity.Clip key;
            public String value;

            public MapUsableTag(EditingActivity.Clip key, String value) {
                this.key = key;
                this.value = value;
            }

            @Override
            public EditingActivity.Clip getKey() {
                return key;
            }

            @Override
            public String getValue() {
                return value;
            }
        }

        public static class MapMergedClip implements BaseMapTag<EditingActivity.Clip, EditingActivity.Clip> {
            public EditingActivity.Clip key;
            public EditingActivity.Clip value;

            public MapMergedClip(EditingActivity.Clip key, EditingActivity.Clip value) {
                this.key = key;
                this.value = value;
            }

            @Override
            public EditingActivity.Clip getKey() {
                return key;
            }

            @Override
            public EditingActivity.Clip getValue() {
                return value;
            }
        }


        public interface BaseMapTag<K, V> {
            K getKey();

            V getValue();
        }

        public static class MapTag<K, V, T extends BaseMapTag<K, V>> extends ArrayList<T> {

            // Key-based lookup (mimics Map.get)
            public V getValueByKey(K key) {
                for (T item : this) {
                    if (Objects.equals(item.getKey(), key)) {
                        return item.getValue();
                    }
                }
                return null;
            }

            // Check if key exists
            public boolean containsKey(K key) {
                for (T item : this) {
                    if (Objects.equals(item.getKey(), key)) return true;
                }
                return false;
            }

            // Remove by key
            public void removeByKey(K key) {
                removeIf(item -> Objects.equals(item.getKey(), key));
            }

            // Since it extends ArrayList, you already have:
            // add(T element) -> adds to end
            // add(int index, T element) -> inserts at position
        }


        private final ArrayList<String> usableTag = new ArrayList<>();
        private final MapTag<EditingActivity.Clip, String, MapUsableTag> tagsMapToUsableTagIndex = new MapTag<>();
        private final MapTag<EditingActivity.Clip, EditingActivity.Clip, MapMergedClip> tagsMergedClipMap = new MapTag<>();

        public int getTagCount()
        {
            return usableTag.size();
        }

        public FilterComplexInfo useTag(int index) {
            if(index < 0 || index >= usableTag.size()) return null;

            String retrieveTag = usableTag.get(index);
            FilterComplexInfo info = new FilterComplexInfo(index, retrieveTag);

            usableTag.remove(index);
            return info;
        }
        public FilterComplexInfo useTag(String tag) {
            if(usableTag.contains(tag))
            {
                int indexTag = usableTag.indexOf(tag);
                FilterComplexInfo info = new FilterComplexInfo(indexTag, tag);
                usableTag.remove(indexTag);
                return info;
            }
            return null;
        }
        public void storeTag(String tag) {
            usableTag.add(tag);
        }
        public void storeTag(String tag, int index) {
            usableTag.add(index, tag);
        }


        public FilterComplexInfo useTag(EditingActivity.Clip key) {

            if(usableTag.contains(tagsMapToUsableTagIndex.getValueByKey(key)))
            {
                String retrieveTag = tagsMapToUsableTagIndex.getValueByKey(key);
                int indexTag = usableTag.indexOf(retrieveTag);
                FilterComplexInfo info = new FilterComplexInfo(indexTag, retrieveTag);

                usableTag.remove(indexTag);
                tagsMapToUsableTagIndex.removeByKey(key);
                return info;
            }
//            else if(tagsMergedClipMap.containsKey(key) && usableTag.contains(tagsMapToUsableTagIndex.get(tagsMergedClipMap.get(key))))
//            {
//                useTag(tagsMergedClipMap.get(key));
//                tagsMergedClipMap.remove(key);
//            }
            return null;
        }
        public FilterComplexInfo useTag(EditingActivity.Clip key, EditingActivity.Clip mergingKey) {
            if(usableTag.contains(tagsMapToUsableTagIndex.getValueByKey(key)))
            {
                String retrieveTag = tagsMapToUsableTagIndex.getValueByKey(key);
                int indexTag = usableTag.indexOf(retrieveTag);
                FilterComplexInfo info = new FilterComplexInfo(indexTag, retrieveTag);

                usableTag.remove(indexTag);
                tagsMapToUsableTagIndex.removeByKey(key);

                tagsMergedClipMap.add(new MapMergedClip(key, mergingKey));
                return info;
            }
            return null;
        }
        public void storeTag(EditingActivity.Clip key, String tag) {
            usableTag.add(tag);

            tagsMapToUsableTagIndex.add(new MapUsableTag(key, tag));
        }
        public void storeTag(EditingActivity.Clip key, String tag, int index) {
            if(index < 0) index = 0;
            if(index >= usableTag.size()) index = usableTag.size() - 1;
            usableTag.add(index, tag);

            tagsMapToUsableTagIndex.add(index, new MapUsableTag(key, tag));
        }


//        public EditingActivity.Clip getKeyFromTag(String tag)
//        {
//            for (Map.Entry<EditingActivity.Clip, String> entry : tagsMapToUsableTagIndex.entrySet()) {
//                if (entry.getValue().equals(tag)) {
//                    return entry.getKey();
//                }
//            }
//            return null;
//        }

        public EditingActivity.Clip getKeyFromTag(String tag) {
            // tagsMapToUsableTagIndex is an ArrayList of MapUsableTag
            for (MapUsableTag entry : tagsMapToUsableTagIndex) {
                // Use the getter from the BaseMapTag interface
                if (Objects.equals(entry.getValue(), tag)) {
                    return entry.getKey();
                }
            }
            return null;
        }


        public EditingActivity.Clip getValidMapKey(EditingActivity.Clip clipKey)
        {
            if(tagsMapToUsableTagIndex.containsKey(clipKey))
                return clipKey;
            if(tagsMergedClipMap.containsKey(clipKey))
                return tagsMergedClipMap.getValueByKey(clipKey);
            return null;
        }




        public static class FilterComplexInfo {
            public int index;
            public String tag;
            public FilterComplexInfo(int index, String tag)
            {
                this.index = index;
                this.tag = tag;
            }
        }
    }

    public static class FfmpegRenderQueue {
        public FfmpegRenderQueueInfo currentRenderQueue;
        private final Queue<FfmpegRenderQueueInfo> taskQueue = new LinkedList<>();
        public boolean isRunning = false;

        public int totalQueue = 0, queueDone = 0;

        public void enqueue(FfmpegRenderQueueInfo task) {
            taskQueue.add(task);
            totalQueue++;
            if (!isRunning) {
                runNext();
            }
        }

        private void runNext() {
            FfmpegRenderQueueInfo task = taskQueue.poll();
            if (task == null) {
                isRunning = false;
                totalQueue = 0;
                queueDone = 0;
                return;
            }
            currentRenderQueue = task;

            isRunning = true;
            queueDone++;
            task.task.run(); // Each task must call runNext() when done
        }

        public void taskCompleted() {
            runNext();
        }
        public void cancelAllTask()
        {
            isRunning = false;
            taskQueue.clear();
            totalQueue = 0;
            queueDone = 0;
            FFmpegKit.cancel();
        }


        public static class FfmpegRenderQueueInfo {
            Runnable task;
            public String taskName;



            RunnableImpl onStatisticBase = new RunnableImpl() {
                @Override
                public <T> void runWithParam(T param) {
                    Statistics stats = (Statistics) param;

//                    double duration = stats.get;

                    Statistics statistics = (Statistics) param;
                    {
                        if (statistics.getTime() > 0) {
//                            int progress = (int) ((statistics.getTime() * 100) / (int) duration);
//                            statusBar.setMax(100);
//                            statusBar.setProgress(progress);
                        }
                    }
                }
            };
            RunnableImpl onLog;

            public FfmpegRenderQueueInfo(String taskName, Runnable task)
            {
                this.task = task;
                this.taskName = taskName;
            }



        }

    }

    /** True when the clip sits on a muted track: that track's sound is off in the export, as in the preview. */
    /** The volume stage that ducks this clip under the clips that duck the others (AudioDuck), or "" when none touches it. */
    private static String duckStage(EditingActivity.Clip clip, RenderSettings rs) {
        if (clip.audioDuck || rs == null) return "";
        return AudioDuck.ffmpegStage(AudioDuck.zonesOf(rs.timeline), clip.startTime, clip.duration, false);   // already turned round (areverse)
    }

    static boolean isTrackMuted(RenderSettings rs, EditingActivity.Clip clip) {
        if (rs == null || rs.timeline == null || rs.timeline.tracks == null) return false;
        for (EditingActivity.Track t : rs.timeline.tracks) {
            if (t != null && t.muted && t.clips != null && t.clips.contains(clip)) return true;
        }
        return false;
    }

    public static class RenderSettings {

        EditingActivity.VideoSettings settings;
        EditingActivity.Timeline timeline;
        MainAreaScreen.ProjectData data;
        EditingActivity.Clip[] clips;
        int renderingIndex;
        boolean isFinal;
        boolean isTemplateCommand;
        boolean isTrimAllowed;
        // When true, generateExportCmdPartially outputs ONLY the mixed audio
        // stream: the filter graph is reduced to the audio statements (see the
        // audioOnly block near the end of generateExportCmdPartially) and there
        // is no video map/codec. Added for the OpenGL export path, which
        // composites video itself (see OpenGLEditNative) but reuses FFmpeg's
        // existing multi-track amix/volume/trim logic for audio.
        // Default false: every existing call site is completely unaffected.
        boolean audioOnly;

        public RenderSettings(EditingActivity.VideoSettings settings, EditingActivity.Timeline timeline, EditingActivity.Clip[] clips, MainAreaScreen.ProjectData data, int renderingIndex, boolean isFinal, boolean isTemplateCommand, boolean isTrimAllowed) {
            this.settings = settings;
            this.timeline = timeline;
            this.clips = clips;
            this.data = data;
            this.renderingIndex = renderingIndex;
            this.isFinal = isFinal;
            this.isTemplateCommand = isTemplateCommand;
            this.isTrimAllowed = isTrimAllowed;
            this.audioOnly = false;
        }

        public RenderSettings() {}

        public void setClips(EditingActivity.Clip[] clips) {
            this.clips = clips;
        }

        public void setAudioOnly(boolean audioOnly) {
            this.audioOnly = audioOnly;
        }
    }


    public static class FFmpegUtilities {
        public static final String[] presetStringList = new String[]{
                EditingActivity.VideoSettings.FfmpegPreset.PLACEBO,
                EditingActivity.VideoSettings.FfmpegPreset.VERYSLOW,
                EditingActivity.VideoSettings.FfmpegPreset.SLOWER,
                EditingActivity.VideoSettings.FfmpegPreset.SLOW,
                EditingActivity.VideoSettings.FfmpegPreset.MEDIUM,
                EditingActivity.VideoSettings.FfmpegPreset.FAST,
                EditingActivity.VideoSettings.FfmpegPreset.FASTER,
                EditingActivity.VideoSettings.FfmpegPreset.VERYFAST,
                EditingActivity.VideoSettings.FfmpegPreset.SUPERFAST,
                EditingActivity.VideoSettings.FfmpegPreset.ULTRAFAST
        };
        public static final String[] tuneStringList = new String[]{
                EditingActivity.VideoSettings.FfmpegTune.FILM,
                EditingActivity.VideoSettings.FfmpegTune.ANIMATION,
                EditingActivity.VideoSettings.FfmpegTune.GRAIN,
                EditingActivity.VideoSettings.FfmpegTune.STILLIMAGE,
                EditingActivity.VideoSettings.FfmpegTune.FASTDECODE,
                EditingActivity.VideoSettings.FfmpegTune.ZEROLATENCY
        };
    }
}


/**
 * Below are old code that don't have much easing type


 public static String generateEasing(float prevValue, float nextValue, float offset, float duration, EditingActivity.EasingType type, String timeUnit)
 {
 StringBuilder expr = new StringBuilder();
 switch (type)
 {
 case LINEAR:
 return expr.append(prevValue).append("+(").append(nextValue).append("-").append(prevValue)
 .append(")*").append(getClipRatio(offset, duration, timeUnit)).toString();
 case EASE_IN:
 return expr.append(prevValue).append("+(").append(nextValue).append("-").append(prevValue)
 .append(")*pow(").append(getClipRatio(offset, duration, timeUnit)).append(",2)").toString();
 case EASE_OUT:
 return expr.append(prevValue).append("+(").append(nextValue).append("-").append(prevValue)
 .append(")*(1-pow(1-").append(getClipRatio(offset, duration, timeUnit)).append(",2))").toString();
 case EASE_IN_OUT:
 break;
 case EXPONENTIAL:
 break;
 case QUADRATIC:
 break;
 case SPRING:
 break;

 }
 /**
 * Linear
 * expr='start + (end-start) * clip((t-offset)/duration,0,1)'
 *
 * Quadratic (Ease in)
 * expr='start + (end-start) * pow(clip((t-offset)/duration,0,1),2)'
 *
 * Quadratic (Ease out)
 * expr='start + (end-start) * (1 - pow(1-clip((t-offset)/duration,0,1),2))'
 *
 * Quadratic (Ease in out)
 * expr='start + (end-start) * (clip((t-offset)/duration,0,1)<0.5 ?
 *     2*pow(clip((t-offset)/duration,0,1),2) :
 *     1 - pow(-2*clip((t-offset)/duration,0,1)+2,2)/2)'
 *
 * Exponential (Ease in)
 * expr='start + (end-start) * (pow(2,10*clip((t-offset)/duration,0,1))-1)/1023'
 *
 * Exponential (Ease out)
 * expr='start + (end-start) * (1 - pow(2,-10*clip((t-offset)/duration,0,1)))'
 *
 * Spring
 * expr='start + (end-start) * (sin(clip((t-offset)/duration)*PI*(0.2+2.5*pow(clip((t-offset)/duration),3)))
 *     * pow(1-clip((t-offset)/duration),2) + clip((t-offset)/duration))'
 *\/

        return "";
                }


 */




/**
 * Below are the failed prompt that looks good enough
 *
 *
 *
 * public static String generateEasing(float prevValue, float nextValue, float offset, float duration,
 *                                     EditingActivity.EasingType type, String timeUnit) {
 *     String r = "clip((t-" + offset + ")/" + duration + ",0,1)";
 *     StringBuilder expr = new StringBuilder();
 *
 *     switch (type) {
 *         // Linear
 *         case LINEAR:
 *             return prevValue + "+(" + (nextValue - prevValue) + ")*" + r;
 *
 *         // Sine
 *         case EASE_IN_SINE:
 *             return prevValue + "+(" + (nextValue - prevValue) + ")*(1-cos(" + r + "*PI/2))";
 *         case EASE_OUT_SINE:
 *             return prevValue + "+(" + (nextValue - prevValue) + ")*sin(" + r + "*PI/2)";
 *         case EASE_IN_OUT_SINE:
 *             return prevValue + "+(" + (nextValue - prevValue) + ")*(-(cos(PI*" + r + ")-1)/2)";
 *
 *         // Quadratic
 *         case EASE_IN_QUAD:
 *             return prevValue + "+(" + (nextValue - prevValue) + ")*pow(" + r + ",2)";
 *         case EASE_OUT_QUAD:
 *             return prevValue + "+(" + (nextValue - prevValue) + ")*(1-pow(1-" + r + ",2))";
 *         case EASE_IN_OUT_QUAD:
 *             return prevValue + "+(" + (nextValue - prevValue) + ")*(" + r + "<0.5 ? 2*pow(" + r + ",2) : 1-pow(-2*" + r + "+2,2)/2)";
 *
 *         // Cubic
 *         case EASE_IN_CUBIC:
 *             return prevValue + "+(" + (nextValue - prevValue) + ")*pow(" + r + ",3)";
 *         case EASE_OUT_CUBIC:
 *             return prevValue + "+(" + (nextValue - prevValue) + ")*(1-pow(1-" + r + ",3))";
 *         case EASE_IN_OUT_CUBIC:
 *             return prevValue + "+(" + (nextValue - prevValue) + ")*(" + r + "<0.5 ? 4*pow(" + r + ",3) : 1-pow(-2*" + r + "+2,3)/2)";
 *
 *         // Quartic
 *         case EASE_IN_QUART:
 *             return prevValue + "+(" + (nextValue - prevValue) + ")*pow(" + r + ",4)";
 *         case EASE_OUT_QUART:
 *             return prevValue + "+(" + (nextValue - prevValue) + ")*(1-pow(1-" + r + ",4))";
 *         case EASE_IN_OUT_QUART:
 *             return prevValue + "+(" + (nextValue - prevValue) + ")*(" + r + "<0.5 ? 8*pow(" + r + ",4) : 1-pow(-2*" + r + "+2,4)/2)";
 *
 *         // Quintic
 *         case EASE_IN_QUINT:
 *             return prevValue + "+(" + (nextValue - prevValue) + ")*pow(" + r + ",5)";
 *         case EASE_OUT_QUINT:
 *             return prevValue + "+(" + (nextValue - prevValue) + ")*(1-pow(1-" + r + ",5))";
 *         case EASE_IN_OUT_QUINT:
 *             return prevValue + "+(" + (nextValue - prevValue) + ")*(" + r + "<0.5 ? 16*pow(" + r + ",5) : 1-pow(-2*" + r + "+2,5)/2)";
 *
 *         // Exponential
 *         case EASE_IN_EXPO:
 *             return prevValue + "+(" + (nextValue - prevValue) + ")*(" + r + "==0?0:pow(2,10*" + r + "-10))";
 *         case EASE_OUT_EXPO:
 *             return prevValue + "+(" + (nextValue - prevValue) + ")*(" + r + "==1?1:1-pow(2,-10*" + r + "))";
 *         case EASE_IN_OUT_EXPO:
 *             return prevValue + "+(" + (nextValue - prevValue) + ")*(" + r + "==0?0:" + r + "==1?1:" + r + "<0.5?pow(2,20*" + r + "-10)/2:(2-pow(2,-20*" + r + "+10))/2)";
 *
 *         // Circular
 *         case EASE_IN_CIRC:
 *             return prevValue + "+(" + (nextValue - prevValue) + ")*(1-sqrt(1-pow(" + r + ",2)))";
 *         case EASE_OUT_CIRC:
 *             return prevValue + "+(" + (nextValue - prevValue) + ")*sqrt(1-pow(" + r + "-1,2))";
 *         case EASE_IN_OUT_CIRC:
 *             return prevValue + "+(" + (nextValue - prevValue) + ")*(" + r + "<0.5?(1-sqrt(1-pow(2*" + r + ",2)))/2:(sqrt(1-pow(-2*" + r + "+2,2))+1)/2)";
 *
 *         // Back
 *         case EASE_IN_BACK:
 *             return prevValue + "+(" + (nextValue - prevValue) + ")*((2.70158*" + r + "*"+ r + "*"+ r + ")-(1.70158*" + r + "*"+ r + "))";
 *         case EASE_OUT_BACK:
 *             return prevValue + "+(" + (nextValue - prevValue) + ")*(1+2.70158*pow(" + r + "-1,3)+1.70158*pow(" + r + "-1,2))";
 *         case EASE_IN_OUT_BACK:
 *             return prevValue + "+(" + (nextValue - prevValue) + ")*(" + r + "<0.5?pow(2*" + r + ",2)*((1.525*2*" + r + ")+1.525)/2:(pow(2*" + r + "-2,2)*((1.525*(2*" + r + "-2))+1.525)+2)/2)";
 *
 *         // Elastic
 *         case EASE_IN_ELASTIC:
 *             return prevValue + "+(" + (nextValue - prevValue) + ")*(" + r + "==0?0:" + r + "==1?1:-pow(2,10*" + r + "-10)*sin((" + r + "*10-10.75)*(2*PI/3)))";
 *         case EASE_OUT_ELASTIC:
 *             return prevValue + "+(" + (nextValue - prevValue) + ")*(" + r + "==0?0:" + r + "==1?1:pow(2,-10*" + r + ")*sin((" + r + "*10-0.75)*(2*PI/3))+1)";
 *         case EASE_IN_OUT_ELASTIC:
 *             return prevValue + "+(" + (nextValue - prevValue) + ")*(" + r + "==0?0:" + r + "==1?1:" + r + "<0.5?-pow(2,20*" + r + "-10)*sin((20*" + r + "-11.125)*(2*PI/4.5))/2:(pow(2,-20*" + r + "+10)*sin((20*" + r + "-11.125)*(2*PI/4.5))/2+1))";
 *
 *         // Bounce
 *         case EASE_IN_BOUNCE:
 *             return prevValue + "+(" + (nextValue - prevValue) + ")*(1-((" + generateBounce(r) + ")))";
 *         case EASE_OUT_BOUNCE:
 *             return prevValue + "+(" + (nextValue - prevValue) + ")*(" + generateBounce(r) + ")";
 *         case EASE_IN_OUT_BOUNCE:
 *             return prevValue + "+(" + (nextValue - prevValue) + ")*(" + r + "<0.5?(1-" + generateBounce("1-2*" + r) + ")/2:(1+" + generateBounce("2*" + r + "-1") + ")/2)";
 *
 *         default:
 *             return prevValue + "";
 *     }
 * }
 *
 * // Helper for Bounce piecewise
 * private static String generateBounce(String r) {
 *     return "(" + r + "<1/2.75?7.5625*"+r+"*"+r+":" +
 *            r + "<2/2.75?7.5625*("+r+"-1.5/2.75)*("+r+"-1.5/2.75)+0.75:" +
 *            r + "<2.5/2.75?7.5625*("+r+"-2.25/2.75)*("+r+"-2.25/2.75)+0.9375:" +
 *            "7.5625*("+r+"-2.625/2.75)*("+r+"-2.625/2.75)+0
 */