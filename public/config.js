window.RAVE = {
  apk: "",
  firebase: {
    apiKey: "AIzaSyB8vX_Dik2pYBRTUQTBDdk3vqGo1LZBgKA",
    authDomain: "raving88.firebaseapp.com",
    databaseURL: "https://raving88-default-rtdb.firebaseio.com",
    projectId: "raving88",
    appId: "1:137939205922:android:b0141c209a40c8159c2f7b"
  }
};
document.addEventListener("DOMContentLoaded", function () {
  document.querySelectorAll("[data-dl]").forEach(function (a) {
    a.href = window.RAVE.apk || "/#install";
  });
});
