(() => {
  const key=location.hash.slice(1), video=document.querySelector('video'), status=document.querySelector('[role=status]');
  if (!/^[0-9a-f]{64}\.m3u8$/.test(key)) {status.textContent='播放地址无效，请从 IDEA 重新打开。';return;}
  const src='media/'+key;
  if (video.canPlayType('application/vnd.apple.mpegurl')) video.src=src;
  else if (window.Hls?.isSupported()) {const hls=new Hls(); hls.loadSource(src); hls.attachMedia(video);window.addEventListener('pagehide',()=>hls.destroy(),{once:true});}
  else status.textContent='此浏览器不支持该媒体格式，请在粉笔官网查看。';
})();
