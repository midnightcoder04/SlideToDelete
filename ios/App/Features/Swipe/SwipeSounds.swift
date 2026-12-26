import AVFoundation

/// Short interface sounds. The ambient session follows the silent switch and leaves music playing.
final class SwipeSounds {
    enum Sound: String, CaseIterable { case delete = "swipe_delete", keep = "swipe_keep", finish = "swipe_finish" }

    private var players: [Sound: AVAudioPlayer] = [:]

    func play(_ sound: Sound) {
        let player = players[sound] ?? Bundle.main.url(forResource: sound.rawValue, withExtension: "wav").flatMap { try? AVAudioPlayer(contentsOf: $0) }
        players[sound] = player
        player?.currentTime = 0
        player?.play()
    }
}
