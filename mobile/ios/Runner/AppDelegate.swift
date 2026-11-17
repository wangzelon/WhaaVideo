import Flutter
import UIKit
import UniformTypeIdentifiers

/// Hosts the platform bridge the library needs on iOS: picking one local file
/// for upload and saving a downloaded original into the app's Documents folder,
/// which the Files app shows because UIFileSharingEnabled is set in Info.plist.
@main
@objc class AppDelegate: FlutterAppDelegate, FlutterImplicitEngineDelegate,
  UIDocumentPickerDelegate
{
  private var filesChannel: FlutterMethodChannel?
  private var pendingPick: FlutterResult?

  override func application(
    _ application: UIApplication,
    didFinishLaunchingWithOptions launchOptions: [UIApplication.LaunchOptionsKey: Any]?
  ) -> Bool {
    return super.application(application, didFinishLaunchingWithOptions: launchOptions)
  }

  func didInitializeImplicitFlutterEngine(_ engineBridge: FlutterImplicitEngineBridge) {
    GeneratedPluginRegistrant.register(with: engineBridge.pluginRegistry)
    let channel = FlutterMethodChannel(
      name: "whaa/mobile_files",
      binaryMessenger: engineBridge.applicationRegistrar.messenger()
    )
    channel.setMethodCallHandler { [weak self] call, result in
      guard let self = self else {
        result(nil)
        return
      }
      switch call.method {
      case "pick":
        self.pick(result: result)
      case "temporaryPath":
        let arguments = call.arguments as? [String: Any]
        let name = arguments?["name"] as? String ?? "download"
        result((self.temporaryDirectory().appendingPathComponent(self.safeName(name))).path)
      case "save":
        let arguments = call.arguments as? [String: Any]
        guard let path = arguments?["path"] as? String,
          let name = arguments?["name"] as? String
        else {
          result(FlutterError(code: "bad_arguments", message: "缺少要保存的文件", details: nil))
          return
        }
        self.save(path: path, name: name, result: result)
      case "discard":
        let arguments = call.arguments as? [String: Any]
        if let path = arguments?["path"] as? String {
          try? FileManager.default.removeItem(atPath: path)
        }
        result(nil)
      default:
        result(FlutterMethodNotImplemented)
      }
    }
    filesChannel = channel
  }

  // MARK: - Picking

  private func pick(result: @escaping FlutterResult) {
    guard pendingPick == nil else {
      result(FlutterError(code: "busy", message: "已经有一个文件选择正在进行", details: nil))
      return
    }
    guard let presenter = topViewController() else {
      result(FlutterError(code: "unavailable", message: "当前没有可以打开文件选择器的界面", details: nil))
      return
    }
    pendingPick = result
    let picker: UIDocumentPickerViewController
    if #available(iOS 14.0, *) {
      picker = UIDocumentPickerViewController(forOpeningContentTypes: [UTType.item], asCopy: true)
    } else {
      picker = UIDocumentPickerViewController(documentTypes: ["public.item"], in: .import)
    }
    picker.delegate = self
    picker.allowsMultipleSelection = false
    presenter.present(picker, animated: true)
  }

  func documentPicker(
    _ controller: UIDocumentPickerViewController,
    didPickDocumentsAt urls: [URL]
  ) {
    guard let result = pendingPick else { return }
    pendingPick = nil
    guard let url = urls.first else {
      result(nil)
      return
    }
    do {
      let name = url.lastPathComponent.isEmpty ? "上传文件" : url.lastPathComponent
      let target = temporaryDirectory().appendingPathComponent(safeName(name))
      try? FileManager.default.removeItem(at: target)
      try FileManager.default.copyItem(at: url, to: target)
      result(["name": name, "path": target.path])
    } catch {
      result(FlutterError(code: "pick_failed", message: "没有读到这个文件", details: nil))
    }
  }

  func documentPickerWasCancelled(_ controller: UIDocumentPickerViewController) {
    let result = pendingPick
    pendingPick = nil
    result?(nil)
  }

  // MARK: - Saving

  private func save(path: String, name: String, result: FlutterResult) {
    do {
      let documents = try FileManager.default.url(
        for: .documentDirectory, in: .userDomainMask, appropriateFor: nil, create: true)
      let target = documents.appendingPathComponent(safeName(name))
      try? FileManager.default.removeItem(at: target)
      try FileManager.default.copyItem(at: URL(fileURLWithPath: path), to: target)
      result(["location": "“文件”App 里的 WhaaVideo/\(target.lastPathComponent)"])
    } catch {
      result(FlutterError(code: "save_failed", message: "文件没有保存", details: nil))
    }
  }

  // MARK: - Helpers

  private func temporaryDirectory() -> URL {
    let directory = FileManager.default.temporaryDirectory.appendingPathComponent("whaa")
    try? FileManager.default.createDirectory(at: directory, withIntermediateDirectories: true)
    return directory
  }

  private func safeName(_ name: String) -> String {
    let illegal = CharacterSet(charactersIn: "\\/:*?\"<>|")
    return name.components(separatedBy: illegal).joined(separator: "_")
  }

  private func topViewController() -> UIViewController? {
    let scenes = UIApplication.shared.connectedScenes.compactMap { $0 as? UIWindowScene }
    let window =
      scenes.flatMap { $0.windows }.first { $0.isKeyWindow }
      ?? scenes.first?.windows.first
    var controller = window?.rootViewController
    while let presented = controller?.presentedViewController {
      controller = presented
    }
    return controller
  }
}
