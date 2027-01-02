import ExpoModulesCore
import UIKit
import os

public class BackgroundDownloaderAppDelegate: ExpoAppDelegateSubscriber {
  public func application(
    _ application: UIApplication,
    handleEventsForBackgroundURLSession identifier: String,
    completionHandler: @escaping () -> Void
  ) {
    backgroundDownloaderLog.notice(
      "handleEventsForBackgroundURLSession received for \(identifier, privacy: .public)"
    )
    if identifier == BackgroundDownloaderModule.primarySessionIdentifier
      || identifier == BackgroundDownloaderModule.powerSaveSessionIdentifier
    {
      BackgroundDownloaderModule.setBackgroundCompletionHandler(
        completionHandler, for: identifier
      )
    }
  }
}

