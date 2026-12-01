/*
 * Copyright 2021 Monterey Bay Aquarium Research Institute
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package org.mbari.vampiresquid.controllers

import org.mbari.vampiresquid.domain.Media
import org.mbari.vampiresquid.etc.jdk.Logging.given
import org.mbari.vampiresquid.repository.VideoReferenceDAO
import org.mbari.vampiresquid.repository.jpa.JPADAOFactory
import org.mbari.vampiresquid.repository.jpa.entity.{VideoEntity, VideoReferenceEntity, VideoSequenceEntity}

import java.net.URI
import java.time.{Duration, Instant}
import java.util as ju
import java.util.{Arrays as JArrays, UUID}
import scala.concurrent.{ExecutionContext, Future}
import scala.jdk.CollectionConverters.*

/**
 * Convenience API for registering a video
 *
 * @author
 *   Brian Schlining
 * @since 2017-03-06T09:20:00
 */
class MediaController(val daoFactory: JPADAOFactory) extends BaseController:

    private val log = System.getLogger(getClass.getName)

    def createMedia(media: Media)(implicit ec: ExecutionContext): Future[Media] =
        require(media.video_sequence_name.isDefined, "videoSequenceName is required")
        require(media.camera_id.isDefined, "cameraId is required")
        require(media.video_name.isDefined, "videoName is required")
        require(media.uri.isDefined, "uri is required")
        require(media.start_timestamp.isDefined, "startTimestamp is required")
        create(
            media.videoSequenceName,
            media.cameraId,
            media.videoName,
            media.uri.get,
            media.startTimestamp,
            media.duration,
            media.container,
            media.videoCodec,
            media.audioCodec,
            media.width,
            media.height,
            media.frameRate,
            media.sizeBytes,
            media.description,
            media.sha512,
            media.videoSequenceDescription,
            media.videoDescription
        )

    def create(
        videoSequenceName: String,
        cameraId: String,
        videoName: String,
        uri: URI,
        start: Instant,
        duration: Option[Duration] = None,
        container: Option[String] = None,
        videoCodec: Option[String] = None,
        audioCodec: Option[String] = None,
        width: Option[Int] = None,
        height: Option[Int] = None,
        frameRate: Option[Double] = None,
        sizeBytes: Option[Long] = None,
        videoRefDescription: Option[String] = None,
        sha512: Option[Array[Byte]] = None,
        videoSequenceDescription: Option[String] = None,
        videoDescription: Option[String] = None
    )(implicit ec: ExecutionContext): Future[Media] =

        val dao = daoFactory.newVideoSequenceDAO()

        dao.runTransaction(vsDao =>
            val vDao  = daoFactory.newVideoDAO(vsDao)
            val vrDao = daoFactory.newVideoReferenceDAO(vsDao)

            var didCreatedVR = false

            val videoReference = vrDao.findByURI(uri) match
                case Some(vr) =>
                    if sha512.isDefined && !JArrays.equals(vr.getSha512, sha512.get) then
                        throw new IllegalArgumentException(
                            s"A video with a URI of $uri " +
                                s"exists, but it has a different checksum than the one you provided"
                        )
                    vr
                case None     =>
                    val vr = new VideoReferenceEntity(
                        uri,
                        container.getOrElse(null),
                        videoCodec.getOrElse(null),
                        audioCodec.getOrElse(null),
                        width.map(Integer.valueOf).getOrElse(null),
                        height.map(Integer.valueOf).getOrElse(null),
                        frameRate.map(java.lang.Double.valueOf).getOrElse(null),
                        sizeBytes.map(java.lang.Long.valueOf).getOrElse(null),
                        videoRefDescription.getOrElse(null),
                        sha512.getOrElse(null)
                    )
                    didCreatedVR = true
                    log.atDebug.log(() => s"Created $vr")

                    val video = vDao.findByName(videoName) match
                        // if a duration if provided, make sure it matches the existing duration
                        case Some(v)
                            if duration.map(d => d.toMillis().equals(v.getDuration.toMillis())).getOrElse(true) &&
                                start.equals(v.getStart()) =>
                            v.addVideoReference(vr)
                            v
                        case None =>
                            val v = new VideoEntity(videoName, start, duration.getOrElse(null), ju.List.of(vr))
                            // val v = Video(videoName, start, duration, List(vr))
                            videoDescription.foreach(v.setDescription)
                            log.atDebug.log(() => s"Created $v")

                            vsDao.findByName(videoSequenceName) match
                                case Some(vs) =>
                                    vs.addVideo(v)
                                    vDao.create(v)
                                case None     =>
                                    val vs = new VideoSequenceEntity(videoSequenceName, cameraId)
                                    vs.addVideo(v)
                                    videoSequenceDescription.foreach(vs.setDescription)
                                    log.atDebug.log(() => s"Created $vs")
                                    vsDao.create(vs)
                            v
                        case _    =>
                            throw new IllegalArgumentException(
                                s"A video with name $videoName " +
                                    s"exists, but it has a different duration and/or start time than the one you provided."
                            )

                    video.addVideoReference(vr)
                    vrDao.create(vr)

                    // Notify messaging service of new video reference
//          if (didCreatedVR) Constants.MESSAGING_SERVICE.newVideoReference(Media.from(vr))

                    vr

            Media.from(videoReference)
        )

    def updateMedia(media: Media)(implicit ec: ExecutionContext): Future[Option[Media]] =
        update(
            media.sha512.orNull,
            Option(media.videoSequenceName),
            Option(media.cameraId),
            Option(media.videoName),
            media.uri,
            Option(media.startTimestamp),
            media.duration,
            media.container,
            media.videoCodec,
            media.audioCodec,
            media.width,
            media.height,
            media.frameRate,
            media.sizeBytes,
            media.description,
            media.videoSequenceDescription,
            media.videoDescription
        )

    def findAndUpdateMedia(
        findFn: VideoReferenceDAO[VideoReferenceEntity] => Option[VideoReferenceEntity],
        media: Media
    )(implicit
        ec: ExecutionContext
    ): Future[Option[Media]] =
        findAndUpdate(
            findFn,
            Option(media.videoSequenceName),
            Option(media.cameraId),
            Option(media.videoName),
            media.sha512,
            media.uri,
            media.start_timestamp,
            media.duration,
            media.container,
            media.videoCodec,
            media.audioCodec,
            media.width,
            media.height,
            media.frameRate,
            media.sizeBytes,
            media.description,
            media.videoSequenceDescription,
            media.videoDescription
        )

    /**
     * @param findFn
     * @param videoSequenceName
     * @param cameraId
     * @param videoName
     * @param sha512
     * @param uri
     * @param start
     * @param duration
     * @param container
     * @param videoCodec
     * @param audioCodec
     * @param width
     * @param height
     * @param frameRate
     * @param sizeBytes
     * @param videoRefDescription
     * @param videoSequenceDescription
     * @param videoDescription
     * @param ec
     * @return
     */
    def findAndUpdate(
        findFn: VideoReferenceDAO[VideoReferenceEntity] => Option[VideoReferenceEntity],
        videoSequenceName: Option[String] = None,
        cameraId: Option[String] = None,
        videoName: Option[String] = None,
        sha512: Option[Array[Byte]] = None,
        uri: Option[URI] = None,
        start: Option[Instant] = None,
        duration: Option[Duration] = None,
        container: Option[String] = None,
        videoCodec: Option[String] = None,
        audioCodec: Option[String] = None,
        width: Option[Int] = None,
        height: Option[Int] = None,
        frameRate: Option[Double] = None,
        sizeBytes: Option[Long] = None,
        videoRefDescription: Option[String] = None,
        videoSequenceDescription: Option[String] = None,
        videoDescription: Option[String] = None
    )(implicit ec: ExecutionContext): Future[Option[Media]] =

        val vrDao = daoFactory.newVideoReferenceDAO()
        val vsDao = daoFactory.newVideoSequenceDAO(vrDao)
        val vDao  = daoFactory.newVideoDAO(vrDao)

        def updateVideoReference(): Option[VideoReferenceEntity] =
            findFn(vrDao)
                .map(vr =>
                    // -- 1. Update VideoReference params
                    container.foreach(vr.setContainer)
                    audioCodec.foreach(vr.setAudioCodec)
                    videoCodec.foreach(vr.setVideoCodec)
                    width.foreach(i => vr.setWidth(i.intValue()))
                    height.foreach(i => vr.setHeight(i.intValue()))
                    frameRate.foreach(i => vr.setFrameRate(i.doubleValue()))
                    sizeBytes.foreach(i => vr.setSize(i.longValue()))
                    uri.foreach(vr.setUri)
                    videoRefDescription.foreach(vr.setDescription)
                    sha512.foreach(vr.setSha512)
                    vr
                )

        def updateVideoSequence(videoReference: VideoReferenceEntity): VideoSequenceEntity =
            val newName = videoSequenceName.getOrElse(videoReference.getVideo.getVideoSequence.getName)
            if videoReference.getVideo.getVideoSequence.getName != newName then
                val vs = vsDao.findByName(newName)
                vs match
                    case None      =>
                        val vss = new VideoSequenceEntity
                        vss.setName(newName)
                        cameraId.foreach(vss.setCameraID)
                        videoSequenceDescription.foreach(vss.setDescription)
                        vsDao.create(vss)
                        vss
                    case Some(vss) =>
                        if cameraId.isDefined && vss.getCameraID != cameraId.get then
                            log.atInfo
                                .log(
                                    s"Changing cameraId from ${vss.getCameraID} to $cameraId for VideoSequence ${vss.getUuid}"
                                )
                        cameraId.foreach(vss.setCameraID)
                        videoSequenceDescription.foreach(vss.setDescription)
                        vss
            else
                val vs = videoReference.getVideo.getVideoSequence
                cameraId.foreach(vs.setCameraID)
                videoSequenceDescription.foreach(vs.setDescription)
                vs

        /**
         * Throws if applying `start`/`duration` would change an existing video that is shared with other video
         * references. Changing it would silently alter the timing of those other media.
         */
        def requireNoSharedTimingChange(video: VideoEntity, videoReference: VideoReferenceEntity): Unit =
            val startChanges    = start.exists(s => Option(video.getStart).forall(_.toEpochMilli != s.toEpochMilli))
            val durationChanges =
                duration.exists(d => Option(video.getDuration).forall(_.toMillis != d.toMillis))
            if startChanges || durationChanges then
                val hasOtherRefs = video.getVideoReferences.asScala.exists(_.getUuid != videoReference.getUuid)
                if hasOtherRefs then
                    throw new IllegalArgumentException(
                        s"Video '${video.getName}' (${video.getUuid}) has other video references. Changing its " +
                            s"start timestamp and/or duration would modify those as well. Use a new video name " +
                            s"instead, or the existing start timestamp and duration."
                    )

        def updateVideo(videoSequence: VideoSequenceEntity, videoReference: VideoReferenceEntity): VideoEntity =
            val newName = videoName.getOrElse(videoReference.getVideo.getName)
            if videoReference.getVideo.getName != newName then
                val v = vDao.findByName(newName)
                v match
                    case None     =>
                        val vv = new VideoEntity
                        vv.setName(newName)
                        if start.isEmpty then
                            throw new RuntimeException(
                                "The update request is moving to a new Video, but no new startTimestamp was provided."
                            )
                        start.foreach(vv.setStart)
                        duration.foreach(vv.setDuration)
                        videoSequence.addVideo(vv)
                        videoDescription.foreach(vv.setDescription)
                        // log.debug(s"Creating new video: $vv" )
                        // vDao.create(vv)  // Don't need to actually call this. JPA creates this for us
                        vv
                    case Some(vv) =>
                        requireNoSharedTimingChange(vv, videoReference)
                        start.foreach(vv.setStart)
                        duration.foreach(vv.setDuration)
                        videoDescription.foreach(vv.setDescription)
                        videoReference.getVideo.removeVideoReference(videoReference)
                        vv.addVideoReference(videoReference)
                        vv
            else
                val v = videoReference.getVideo
                requireNoSharedTimingChange(v, videoReference)
                start.foreach(v.setStart)
                duration.foreach(v.setDuration)
                videoDescription.foreach(v.setDescription)
                v

        val f = vrDao.runTransaction(_ =>
            updateVideoReference().map(vr =>
                val vs = updateVideoSequence(vr)
                val v  = updateVideo(vs, vr)
                v.addVideoReference(vr)

                vr
            )
        )
        f.onComplete(_ => vrDao.close())
        f.map(_.map(Media.from))

    /**
     * Mostly this is to deal with video files that have been moved
     * @param sha512
     * @param videoSequenceName
     * @param cameraId
     * @param videoName
     * @param uri
     * @param start
     * @param duration
     * @param container
     * @param videoCodec
     * @param audioCodec
     * @param width
     * @param height
     * @param frameRate
     * @param sizeBytes
     * @param videoRefDescription
     * @param ec
     * @return
     */
    def update(
        sha512: Array[Byte],
        videoSequenceName: Option[String] = None,
        cameraId: Option[String] = None,
        videoName: Option[String] = None,
        uri: Option[URI] = None,
        start: Option[Instant] = None,
        duration: Option[Duration] = None,
        container: Option[String] = None,
        videoCodec: Option[String] = None,
        audioCodec: Option[String] = None,
        width: Option[Int] = None,
        height: Option[Int] = None,
        frameRate: Option[Double] = None,
        sizeBytes: Option[Long] = None,
        videoRefDescription: Option[String] = None,
        videoSequenceDescription: Option[String] = None,
        videoDescription: Option[String] = None
    )(implicit ec: ExecutionContext): Future[Option[Media]] =
        findAndUpdate(
            d => d.findBySha512(sha512),
            videoSequenceName,
            cameraId,
            videoName,
            Option(sha512),
            uri,
            start,
            duration,
            container,
            videoCodec,
            audioCodec,
            width,
            height,
            frameRate,
            sizeBytes,
            videoRefDescription,
            videoSequenceDescription,
            videoDescription
        )

    /**
     * Move a videoReference to a different video under the videoReference's current videoSequence
     *
     * @param videoReferenceUuid
     * @param videoName
     * @param start
     * @param duration
     * @param ec
     * @return
     */
    def moveVideoReference(videoReferenceUuid: UUID, videoName: String, start: Instant, duration: Duration)(implicit
        ec: ExecutionContext
    ): Future[Option[Media]] =

        val vrDao = daoFactory.newVideoReferenceDAO()
        val vDao  = daoFactory.newVideoDAO(vrDao)

        val f = vrDao.runTransaction(d =>
            d.findByUUID(videoReferenceUuid) match
                case None                 =>
                    log.atDebug.log(s"moveVideoReference: Unable to find videoReference.uuid = ${videoReferenceUuid}")
                    None
                case Some(videoReference) =>
                    if videoReference.getVideo.getName == videoName then
                        log.atDebug
                            .log(
                                s"moveVideoReference: videoReference.uuid = ${videoReferenceUuid} already has video.name = $videoName. No changes made."
                            )
                        Some(Media.from(videoReference))
                    else
                        vDao.findByName(videoName) match
                            case None =>
                                log.atDebug
                                    .log(
                                        s"moveVideoReference: Creating new video named $videoName for videoReference.uuid = $videoReferenceUuid"
                                    )
                                val oldVideo      = videoReference.getVideo
                                val videoSequence = oldVideo.getVideoSequence
                                oldVideo.removeVideoReference(videoReference)
                                val newVideo      = new VideoEntity(videoName, start, duration, ju.List.of(videoReference))
                                videoSequence.addVideo(newVideo)
                                vDao.create(newVideo)
                                if oldVideo.getVideoReferences.isEmpty then
                                    log.atDebug
                                        .log(s"moveVideoReference: Deleting empty video named ${oldVideo.getName}")
                                    vDao.delete(oldVideo)
                                Some(Media.from(videoReference))

                            case Some(video) =>
                                if video.getDuration == duration && video.getStart == start then
                                    log.atDebug
                                        .log(
                                            s"moveVideoReference: Moving videoReference.uuid = $videoReferenceUuid to existing video.name = $videoName"
                                        )
                                    videoReference.getVideo.removeVideoReference(videoReference)
                                    video.addVideoReference(videoReference)
                                    Some(Media.from(videoReference))
                                else
                                    log.atDebug
                                        .log(
                                            s"moveVideoReference: videoReference.uuid = $videoReferenceUuid has different start or duration than an existing video.name = $videoName"
                                        )
                                    None
        )
        f.onComplete(_ => vrDao.close())
        f

    def findByVideoReferenceUuid(
        videoReferenceUuid: UUID
    )(implicit ec: ExecutionContext): Future[Option[Media]] =
        val dao = daoFactory.newVideoReferenceDAO()
        val f   = dao.runReadOnlyTransaction(d =>
            d.findByUUID(videoReferenceUuid)
                .map(Media.from(_))
        )
        f.onComplete(_ => dao.close())
        f

    def findBySha512(sha512: Array[Byte])(implicit ec: ExecutionContext): Future[Option[Media]] =
        val dao = daoFactory.newVideoReferenceDAO()
        val f   = dao.runReadOnlyTransaction(d =>
            d.findBySha512(sha512)
                .map(Media.from(_))
        )
        f.onComplete(_ => dao.close())
        f

    def findByVideoSequenceName(
        name: String
    )(implicit ec: ExecutionContext): Future[Iterable[Media]] =
        val dao = daoFactory.newVideoSequenceDAO()
        val f   = dao.runReadOnlyTransaction(d =>
            d.findByName(name)
                .map(v => v.getVideoReferences.asScala)
                .map(v => v.map(Media.from))
                .getOrElse(Nil)
        )
        f.onComplete(_ => dao.close())
        f

    def findByVideoSequenceNames(
        names: Iterable[String],
        offset: Option[Int] = None,
        limit: Option[Int] = None
    )(implicit ec: ExecutionContext): Future[Seq[Media]] =
        import org.mbari.vampiresquid.repository.jpa.extensions.* // add runTransaction to EntityManager
        val dao = daoFactory.newMediaDAO()
        val f   = dao.entityManager.runReadOnlyTransaction(_ => dao.findByNames(names, offset, limit))
        f.onComplete(_ => dao.close())
        f

    def findByVideoSequenceNameAndTimestamp(name: String, ts: Instant)(implicit
        ec: ExecutionContext
    ): Future[Iterable[Media]] =
        findByVideoSequenceName(name)
            .map(ms => ms.filter(m => m.contains(ts)))

    def findByCameraIdAndTimestamp(cameraId: String, ts: Instant)(implicit
        ec: ExecutionContext
    ): Future[Iterable[Media]] =
        val dao = daoFactory.newVideoSequenceDAO()
        val f   = dao.runReadOnlyTransaction(d =>
            d.findByCameraIDAndTimestamp(cameraId, ts)
                .flatMap(vs => vs.getVideoReferences.asScala)
                .map(Media.from(_))
                .filter(m => m.contains(ts))
        )
        f.onComplete(_ => dao.close())
        f

    def findByCameraIdAndTimestamps(cameraId: String, startTime: Instant, endTime: Instant)(implicit
        ec: ExecutionContext
    ): Future[Iterable[Media]] =
        val dao = daoFactory.newVideoDAO()
        val f   = dao.runReadOnlyTransaction(d =>
            d.findBetweenTimestamps(startTime, endTime)
                .filter(v => v.getVideoSequence.getCameraID == cameraId)
                .flatMap(v => v.getVideoReferences.asScala)
                .map(Media.from(_))
        )
        f.onComplete(_ => dao.close())
        f

    /**
     * Finds all videoreferences that overlap in time with the provided one. Be aware that the returned media will
     * include the one with the matching UUID.
     * @param videoReferenceUuid
     *   The UUID for the videoreference of interest
     * @param ec
     *   The execution context
     * @return
     *   All videoreferences (as media), in the same video-sequence that overlap with the videoreference in time.
     *   (Returns will include the videoreference that matches the UUID)
     */
    def findConcurrent(
        videoReferenceUuid: UUID
    )(implicit ec: ExecutionContext): Future[Iterable[Media]] =
        val dao = daoFactory.newVideoReferenceDAO()
        val f   = dao.runReadOnlyTransaction(d =>
            d.findConcurrent(videoReferenceUuid)
                .map(Media.from(_))
        )
        f.onComplete(_ => dao.close())
        f

    /**
     * Finds all videoreferences that overlap in time with the provided one, and filters them to only those that contain
     * the provided timestamp. Be aware that the returned media will include the one with the matching UUID if it
     * contains the timestamp.
     * @param videoReferenceUuid
     *   The UUID for the videoreference of interest
     * @param timestamp
     *   The timestamp of interest
     * @param ec
     *   The execution context
     * @return
     *   All videoreferences (as media) that overlap with the videoreference in time and contain the timestamp
     */
    def findConcurrentAtTimestamp(
        videoReferenceUuid: UUID,
        timestamp: Instant
    )(implicit ec: ExecutionContext): Future[Iterable[Media]] =
        findConcurrent(videoReferenceUuid)
            .map(_.filter(m => m.contains(timestamp)))

    def findByVideoName(name: String)(implicit ec: ExecutionContext): Future[Iterable[Media]] =
        val dao = daoFactory.newVideoDAO()
        val f   = dao.runReadOnlyTransaction(d =>
            d.findByName(name) match
                case None    => Nil
                case Some(v) => v.getVideoReferences.asScala.map(Media.from(_))
        )
        f.onComplete(_ => dao.close())
        f

    def findByURI(uri: URI)(implicit ec: ExecutionContext): Future[Option[Media]] =
        val dao = daoFactory.newVideoReferenceDAO()
        val f   = dao.runReadOnlyTransaction(d => d.findByURI(uri).map(Media.from(_)))
        f.onComplete(_ => dao.close())
        f

    def findByFileName(filename: String)(implicit ec: ExecutionContext): Future[Iterable[Media]] =
        val dao = daoFactory.newVideoReferenceDAO()
        val f   = dao.runReadOnlyTransaction(d => d.findByFileName(filename).map(Media.from(_)))
        f.onComplete(_ => dao.close())
        f
